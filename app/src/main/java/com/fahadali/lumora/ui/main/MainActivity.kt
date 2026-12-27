package com.fahadali.lumora.ui.main

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.Fragment
import androidx.fragment.app.commitNow
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import androidx.lifecycle.withStarted
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.databinding.ActivityMainBinding
import com.fahadali.lumora.multiview.MultiViewActivity
import com.fahadali.lumora.ui.browse.BrowseFragment
import com.fahadali.lumora.ui.common.ChipEditor
import com.fahadali.lumora.ui.common.EdgeToEdge
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.guide.TvGuideFragment
import com.fahadali.lumora.ui.home.HomeFragment
import com.fahadali.lumora.ui.library.LibraryFragment
import com.fahadali.lumora.ui.m3e.components.ChoiceDialogFragment
import com.fahadali.lumora.ui.m3e.components.ConfirmDialogFragment
import com.fahadali.lumora.ui.m3e.components.OwnHeaderPage
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.playlists.PlaylistDialogs
import com.fahadali.lumora.ui.search.SearchFragment
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * True until this process creates its first MainActivity. A MainActivity restored from saved state
 * while it is still true comes back after the process was killed (the app was away a while), not
 * after a fold: a fold recreates the screen in the same process, with this already false.
 */
private var freshProcess = true

/**
 * An IPTV initial's disc and ink with no title colour (MainActivity.letterTint): the neutral seed's
 * Neutral scheme, its primaryContainer kept dark and its ink lifted to read on it. A constant: made once.
 */
private val NEUTRAL_LETTER_TINT: Pair<Int, Int> by lazy {
    val cs = com.materialkolor.dynamicColorScheme(
        seedColor = androidx.compose.ui.graphics.Color(com.fahadali.lumora.ui.lumen.ArtPalette.NEUTRAL_SEED),
        isDark = true,
        isAmoled = false,
        style = com.materialkolor.PaletteStyle.Neutral,
        specVersion = com.materialkolor.dynamiccolor.ColorSpec.SpecVersion.SPEC_2025,
    )
    val container = com.fahadali.lumora.ui.m3e.darkContainer(cs.primaryContainer)
    val ink = com.fahadali.lumora.ui.m3e.legibleOnContainer(container, cs.onPrimaryContainer)
    container.toArgb() to ink.toArgb()
}

/**
 * The app shell (W2-SHELL, docs/M3E_MIGRATION.md "Shell"): Material 3 Expressive, one immersive
 * page on every screen size. The sections are hidden / shown fragments; over them the top strip
 * ([ShellTopStrip], rendered from [topBar]: back on the sub pages, the actions folded into the
 * profile) and the bottom bar ([LumoraNavigationBar]: an M3E ShortNavigationBar). No SESL
 * toolbar, no collapsing header, no desk. Settings (incl. playlists & refresh) opens from the
 * strip. A launch splash holds until Home's data is ready.
 */
class MainActivity : AppCompatActivity(), PlaylistHost, com.fahadali.lumora.ui.lumen.moments.PageCoverHost,
    com.fahadali.lumora.data.download.DownloadNoticeHost {

    private lateinit var binding: ActivityMainBinding

    /**
     * The desk is gone for good (W2-SHELL): always false. Kept until W2-SWEEP removes the desk's
     * files and their tests (DeskScreenTest reads it).
     */
    val deskActive: Boolean get() = false

    /** Read by the desk's stage page until W2-SWEEP deletes it; nothing selects a stage title now. */
    val stageKey: MutableStateFlow<String?> = MutableStateFlow(null)

    private val repo by lazy { app.repository }
    private val settings by lazy { app.settings }

    override lateinit var dialogs: PlaylistDialogs
        private set

    /** The playlist every section shows. Falls back to the first one if none is chosen. */
    override lateinit var activePlaylist: StateFlow<PlaylistEntity?>
        private set
    override lateinit var playlists: StateFlow<List<PlaylistEntity>>
        private set
    override val refreshing: StateFlow<Set<Long>> by lazy {
        RefreshScheduler.observeRefreshing(this).stateIn(lifecycleScope, SharingStarted.Eagerly, emptySet())
    }

    /** False until the playlist table has answered once (so we never flash "no playlists"). */
    lateinit var playlistsLoaded: StateFlow<Boolean>
        private set

    /** True only once loaded AND empty. */
    lateinit var hasNoPlaylists: StateFlow<Boolean>
        private set

    /** Search text from the toolbar search mode; SearchFragment observes it. */
    val searchQuery = MutableStateFlow("")

    private var current = R.id.nav_home
    private lateinit var tabBar: LumoraNavigationBar
    lateinit var edge: EdgeToEdge
        private set
    val isEdgeReady: Boolean get() = ::edge.isInitialized
    private lateinit var strip: ShellTopStrip

    /** The profile button at the bottom (Settings › Appearance › Profile button = Bottom, W4-PROFILE). */
    private lateinit var fab: ShellProfileFab

    /** The profile button's place, read in onCreate and again in onResume (back from Settings). */
    private var profileBottom = false
    private lateinit var searchPill: com.fahadali.lumora.ui.common.SearchPill

    /** The top strip's state (back, actions, profile, downloads): built by [updateMenu]. */
    val topBar = ShellTopBarModel()

    /** The bottom bar (ShellScreenTest reads its tabs). */
    val navigationBar: LumoraNavigationBar get() = tabBar

    /** The top strip (ShellScreenTest / HomeRemoteScreenTest open and fold its actions). */
    val topStrip: ShellTopStrip get() = strip

    /** The profile FAB (ProfileFabScreenTest). */
    val profileFab: ShellProfileFab get() = fab

    /**
     * The download pill over the bar (W6-DLVISIBLE): this profile's downloads on every main tab
     * (DownloadPillScreenTest reads it).
     */
    private lateinit var pill: ShellDownloadPill
    val downloadPill: ShellDownloadPill get() = pill

    /** The section on screen (its R.id.nav_* id). */
    val section: Int get() = current

    /**
     * THIS profile's downloads at a glance (W6-DLVISIBLE, Downloads.summaryFor): the pill, the
     * strip's ring (running ones only) and its Downloads button (ShellTopBarRules.downloadsBusy).
     */
    private var downloadSummary = com.fahadali.lumora.data.download.DownloadSummary.EMPTY

    /**
     * The strip's (and the FAB's) ring: this profile's running downloads together (0 with no total
     * known), null when none run, and null while the download pill (or Library's own Downloads
     * section) says the same on the page: one percent on screen, never two
     * (DownloadPillRules.profileRing; round 1 critics: 41% on the pill and round the avatar at once).
     */
    private val downloadRing: Float?
        get() = if (downloadSummary.active > 0 && (!::pill.isInitialized || pill.profileRing)) downloadSummary.fraction ?: 0f else null

    /** The floating bar view, so sections can keep their last row clear of it. */
    override val floatingBar: View get() = binding.floatingTabBar

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            dialogs.showM3u(fileUri = uri)
        }
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private var onImage: ((android.net.Uri?) -> Unit)? = null
    /** A photo picked while the screen was recreated (folded with the picker open), not yet taken. */
    private var pickedMeanwhile: android.net.Uri? = null
    private var pickAnswered = false
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val cb = onImage
        onImage = null
        if (cb != null) cb(uri) else { pickedMeanwhile = uri; pickAnswered = true }
    }

    /** System photo picker (no storage permission needed). */
    fun pickImage(cb: (android.net.Uri?) -> Unit) {
        onImage = cb
        pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    /** After a fold: the answer of a photo picker opened before it (now, or when it comes). */
    fun awaitImage(cb: (android.net.Uri?) -> Unit) {
        if (pickAnswered) {
            pickAnswered = false
            cb(pickedMeanwhile.also { pickedMeanwhile = null })
        } else onImage = cb
    }

    /** Set by Home once its first rows are on screen; releases the launch splash. */
    private var ready = false
    private var splash: androidx.core.splashscreen.SplashScreenViewProvider? = null

    private var homeUp = false

    /** A chooser / picker is the first thing on screen: drop the splash at once (Home loads behind). */
    private fun releaseSplashNow() {
        ready = true
        splash?.let(::dismissSplash)
    }

    /**
     * The page is under the start question, "Who's watching?" or the loading curtain. Checked
     * without creating them (they are lazy).
     */
    override val pageCovered: Boolean
        get() = (chooserLazy.isInitialized() && chooser.isShowing) ||
            (profilePickerLazy.isInitialized() && profilePicker.isShowing) ||
            (curtainLazy.isInitialized() && curtain.isShowing)

    private var lastCovered: Boolean? = null

    /**
     * Tells the pages whether they are under the start question / "Who's watching?" / the curtain:
     * a covered Home stops its hero, holds its field still and puts off the trailer warm-up. Run on
     * every global layout (the overlays come and go by add / remove / visibility); one boolean
     * compare when nothing changed.
     */
    private fun syncCovered() {
        val c = pageCovered
        if (c == lastCovered) return
        lastCovered = c
        // The download pill steps aside under the curtain / the questions (W6-DLVISIBLE).
        if (::pill.isInitialized) pill.setCovered(c)
        supportFragmentManager.fragments.forEach { (it as? com.fahadali.lumora.ui.home.HomeFragment)?.setCovered(c) }
    }

    /** Home got its rows while covered: the other tabs are built once the page is uncovered. */
    private var warmDeferred = false

    fun markReady() {
        if (homeUp) return
        homeUp = true
        // Under the start question / "Who's watching?": building four more tabs and filling every
        // row behind it is what made the very first screen sluggish (2026-10-28). The pick switches
        // the profile and warms up itself; picking the one already open warms up afterwards.
        if (pageCovered) {
            ready = true
            splash?.let(::dismissSplash)
            warmDeferred = true
            return
        }
        // Home has rows: build the other tabs and fill every row behind the splash, then let it go.
        warmUp {
            ready = true
            splash?.let(::dismissSplash)
            if (!chooser.isShowing && !profilePicker.isShowing) {
                playEntrance()
                startOnLast()
            }
        }
    }

    /** Asked for in Settings: with IPTV, straight to the channel watched last. Once per start of the app, not after a fold. */
    private fun startOnLast() {
        val p = activePlaylist.value ?: return
        if (startedOnLast || p.isStremio || !com.fahadali.lumora.ui.settings.SettingsKeys.TV_START_LAST.get(settings.prefs)) return
        startedOnLast = true
        lifecycleScope.launch {
            val ch = repo.observeRecentChannels(p.id).first().firstOrNull { it.kind == com.fahadali.lumora.data.db.Kind.LIVE } ?: return@launch
            lifecycle.withResumed { com.fahadali.lumora.ui.common.Navigator.open(this@MainActivity, ch) }
        }
    }

    // ── Loading behind the splash / curtain ─────────────────────────────────────

    private val curtainLazy = lazy { LoadingCurtain(this) }
    private val curtain: LoadingCurtain by curtainLazy
    private var warmJob: kotlinx.coroutines.Job? = null

    /**
     * Builds every tab (hidden), waits until each page's rows are loaded and its posters are cached,
     * then runs [done]. At least [WARMUP_MIN_MS] (so the spinner doesn't flash), at most [WARMUP_MAX_MS].
     */
    /**
     * Completions waiting on a warm-up. A new warm-up replaces the JOB but must not drop the
     * previous caller's `done`: that is how the splash stayed up (markReady's completion, which
     * dismisses it, was cancelled by the next warm-up).
     */
    private val warmPending = mutableListOf<() -> Unit>()

    /** The open playlist's list comes in for the first time: the curtain stands for that ("Setting up"), and there are no rows to wait for. */
    private val settingUp: Boolean
        get() = activePlaylist.value?.let { com.fahadali.lumora.data.ImportProgress.comingIn(it) && it.id in refreshing.value } == true

    private fun liftCurtain() {
        if (settingUp) return
        curtain.hide { playEntrance() }
        // Over to IPTV, or IPTV was the answer to the start question.
        startOnLast()
    }

    private fun warmUp(whole: Boolean = false, done: () -> Unit) {
        warmPending += done
        warmJob?.cancel()
        warmJob = lifecycleScope.launch {
            val started = android.os.SystemClock.elapsedRealtime()
            // Over to another playlist: the page on screen first, alone, and until it is really in. With the other tabs' queries
            // beside it a long playlist wasn't ready within [WARMUP_MAX_MS], and the curtain lifted off the old one.
            if (whole) kotlinx.coroutines.withTimeoutOrNull(SWITCH_MAX_MS) {
                if (hasNoPlaylists.value || settingUp) return@withTimeoutOrNull
                val p = activePlaylist.first { it != null } ?: return@withTimeoutOrNull
                (supportFragmentManager.findFragmentByTag("section_$current") as? com.fahadali.lumora.ui.home.HomeFragment)?.awaitRows(p.id)
            }
            kotlinx.coroutines.withTimeoutOrNull(WARMUP_MAX_MS) {
                // Nothing to load yet (first launch, no playlist): don't hold the splash.
                if (hasNoPlaylists.value || settingUp) return@withTimeoutOrNull
                val p = activePlaylist.first { it != null } ?: return@withTimeoutOrNull
                preloadTabs()
                val pages = (TABS + current).mapNotNull { supportFragmentManager.findFragmentByTag("section_$it") as? com.fahadali.lumora.ui.home.HomeFragment }.distinct()
                kotlinx.coroutines.coroutineScope {
                    pages.map { page -> async { page.prepare(p.id) } }.forEach { it.await() }
                }
            }
            val left = WARMUP_MIN_MS - (android.os.SystemClock.elapsedRealtime() - started)
            if (left > 0) kotlinx.coroutines.delay(left)
            val waiting = warmPending.toList()
            warmPending.clear()
            waiting.forEach { it() }
        }
    }

    /** Show the curtain, switch what's active, and lift it when every page is ready. */
    /**
     * [onReady]: called instead of lifting the curtain (the profile picker stays up as the loading
     * screen and hands over with its own animation).
     */
    private fun switchPlaylist(id: Long, onReady: (() -> Unit)? = null) {
        if (id == activePlaylist.value?.id) {
            onReady?.invoke()
            // The page was ready under the question: the other tabs now, once the hand-over is drawn.
            if (warmDeferred) {
                warmDeferred = false
                android.os.Looper.myQueue().addIdleHandler { if (!isFinishing) warmUp {}; false }
            }
            return
        }
        warmDeferred = false
        if (onReady == null) curtain.show()
        if (current != R.id.nav_home && current !in TABS) select(R.id.nav_home, fromUser = false)
        settings.activePlaylistId = id
        lifecycleScope.launch {
            activePlaylist.first { it?.id == id }
            // A longer wait says what it is.
            val words = if (onReady != null) null else lifecycleScope.launch {
                kotlinx.coroutines.delay(SWITCH_WORDS_MS)
                if (curtain.isShowing && !settingUp) curtain.show(activePlaylist.value?.name, getString(R.string.r3_nav_curtain_loading))
            }
            warmUp(whole = true) {
                words?.cancel()
                // The hand-over commits fragments and animates. Finishing it after the user had left
                // (profile switch, then straight out of the app) threw "state already saved".
                lifecycleScope.launch {
                    lifecycle.withResumed {
                        if (onReady != null) onReady() else liftCurtain()
                    }
                }
            }
        }
    }

    val flight by lazy { ProfileFlight(this) }

    /**
     * The page arriving after a switch (P80, docs/DESIGN_CINEMATIC.md 6): Home plays its own
     * entrance; any other page rises 16dp over 240ms (Motion.DECELERATE) with a settle step after.
     * The tab bar doesn't fly in: it is already in place, and the curtain's fade uncovers it.
     */
    private fun playEntrance() {
        val page = supportFragmentManager.findFragmentByTag("section_$current")
        (page as? com.fahadali.lumora.ui.home.HomeFragment)?.playEntrance()
            ?: page?.view?.let { v ->
                v.animate().cancel()
                v.alpha = 0f
                v.translationY = ENTRANCE_RISE_DP * resources.displayMetrics.density
                v.animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(ENTRANCE_MS)
                    .setInterpolator(com.fahadali.lumora.ui.common.Motion.DECELERATE).start()
                // The settle step (CLAUDE.md "Animations"): a cancelled entrance never leaves the page
                // faded or low.
                v.postDelayed({ if (v.alpha != 1f || v.translationY != 0f) com.fahadali.lumora.ui.common.Motion.settle(v) }, ENTRANCE_MS + SETTLE_AFTER_MS)
            }
    }

    override fun onRestart() {
        super.onRestart()
        // Back after a long time AWAY FROM THE APP: Android may have dropped images and page state,
        // which showed as an empty tab, so the pages are rebuilt behind the curtain like a fresh
        // launch. Measured app-wide (LumoraApp.backgroundedAt): the old per-activity stamp also fired
        // when our own Player or Details page opened, so finishing a 40-minute film replayed the
        // whole curtain and entrance.
        val away = app.backgroundedAt
        if (away > 0L && android.os.SystemClock.elapsedRealtime() - away > REBUILD_AFTER_MS) {
            // "Ask for the PIN again" puts "Who's watching?" over the page in onStart (P40): it
            // covers the rebuild, so no curtain (the PIN came up over the loading screen).
            val gated = app.relockDue()
            if (!gated) curtain.show()
            rebuildSections()
            warmUp { if (!gated) liftCurtain() }
        }
    }

    private fun rebuildSections() {
        if (supportFragmentManager.isStateSaved) return
        supportFragmentManager.commitNow {
            supportFragmentManager.fragments.filter { it.tag?.startsWith("section_") == true }.forEach { remove(it) }
        }
        select(current, fromUser = false)
    }

    /**
     * Nuvio-style launch: the splash (app icon) stays while Home loads, with One UI's circular
     * spinner under the icon. The system splash hands its view to us as soon as our first frame
     * is ready; we add the spinner to it and fade it all out when Home has real content.
     */
    private fun setupSplash() {
        installSplashScreen().apply {
            setOnExitAnimationListener { provider ->
                if (ready) {
                    dismissSplash(provider)
                    return@setOnExitAnimationListener
                }
                splash = provider
                val root = provider.view as? android.view.ViewGroup
                if (root != null) {
                    val d = resources.displayMetrics.density
                    // No icon on some launches (warm start / empty splash style): the getter then throws.
                    val icon: View? = runCatching { provider.iconView }.getOrNull()
                    val iconHalf = (icon?.height?.takeIf { it > 0 } ?: (160 * d).toInt()) / 2
                    // M3E's contained loading indicator (docs/M3E_MIGRATION.md "Loading"), not a stock spinner.
                    val spinner = com.fahadali.lumora.ui.m3e.components.LoadingIndicatorView(this@MainActivity).apply {
                        alpha = 0f
                        // Only show it if loading isn't instant (no flash on fast launches).
                        animate().alpha(1f).setStartDelay(SPINNER_DELAY_MS).setDuration(200).start()
                        translationY = iconHalf + 40 * d
                    }
                    root.addView(
                        spinner,
                        android.widget.FrameLayout.LayoutParams(
                            (48 * d).toInt(), (48 * d).toInt(), android.view.Gravity.CENTER,
                        ),
                    )
                }
                // Never hold forever (slow provider / no playlist).
                root?.postDelayed({ splash?.let(::dismissSplash) }, SPLASH_MAX_MS)
            }
        }
    }

    private fun dismissSplash(provider: androidx.core.splashscreen.SplashScreenViewProvider) {
        splash = null
        provider.view.animate().alpha(0f).setDuration(220)
            .withEndAction { provider.remove() }.start()
    }

    private fun preloadTabs() {
        if (com.fahadali.lumora.ui.common.DebugFlags.noPreload) return
        if (isFinishing || supportFragmentManager.isStateSaved) return
        val missing = TABS.filter { supportFragmentManager.findFragmentByTag("section_$it") == null }
        if (missing.isEmpty()) return
        // commitNow: synchronous, so a tab tapped right after can never add a second copy.
        supportFragmentManager.commitNow {
            setReorderingAllowed(true)
            // No SESL default push here either (it can leave a page offset).
            setCustomAnimations(R.animator.page_none, R.animator.page_none, R.animator.page_none, R.animator.page_none)
            missing.forEach { id ->
                val f = createSection(id)
                add(R.id.fragment_container, f, "section_$id")
                hide(f)
            }
            // Hidden = GONE, which skips layout, so rows/posters would still bind on first visit.
            // INVISIBLE instead: laid out, bound and images loading, just never drawn.
        }
        missing.forEach { id ->
            supportFragmentManager.findFragmentByTag("section_$id")
                ?.takeIf { it.isHidden }?.view?.visibility = View.INVISIBLE
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        setupSplash()
        super.onCreate(savedInstanceState)
        val newProcess = freshProcess
        freshProcess = false
        // Lumora (B.6, B.8): yesterday's palettes read from disk now, so the first frame knows them;
        // the palette on screen before a recreate comes back at once (it snaps for 300 ms).
        com.fahadali.lumora.ui.lumen.PaletteStore.preload(this)
        com.fahadali.lumora.ui.lumen.LumenHost.of(this).restore(savedInstanceState)
        // The desk is gone (W2-SHELL): a stage fragment restored from an older version's state is
        // dropped before it has a view, and an old "lumora_stage" bundle is simply ignored.
        supportFragmentManager.findFragmentByTag(OLD_STAGE_TAG)?.let { old ->
            supportFragmentManager.commitNow { remove(old) }
        }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        com.fahadali.lumora.ui.settings.WhatsNewDialog.openAll = { a ->
            a.startActivity(com.fahadali.lumora.ui.settings.SettingsActivity.intent(a, com.fahadali.lumora.ui.settings.SettingsActivity.Page.CHANGES))
        }
        com.fahadali.lumora.ui.settings.UpdateOffer.follow(this, covered = { pageCovered })
        dialogs = PlaylistDialogs(this) { pickFile.launch(arrayOf("*/*")) }
        edge = EdgeToEdge.install(this, binding.shellRoot, binding.fragmentContainer)

        // The top strip (docs/M3E_MIGRATION.md "Shell"): rendered from [topBar], under the status
        // bar (the activity's insets listener hands it the height), its band drawn by the protection.
        strip = ShellTopStrip(
            binding.shellTopStrip,
            onAction = ::onTopAction,
            onBack = { onBackPressedDispatcher.onBackPressed() },
            // Long-press the profile: arrange / hide the strip's buttons (fold-safe dialog).
            onProfileLongPress = { ChipEditor.show(this) },
            pageOf = { id -> supportFragmentManager.findFragmentByTag("section_$id")?.view },
        )
        strip.onTopBand = { bottom, p -> edge.setTopBand(bottom, p) }
        edge.onTopInset { strip.setTopInset(it) }
        // Only the profile avatar on the strip (its actions folded into it, or none; no back
        // button): content under the top gets the status bar filled in and one long fade over the
        // strip's line, not the page colour held down to the avatar's lower edge (round 4 critics:
        // a ~94dp dark slab whose short fade sliced the first poster row). The actions out or a back
        // button: the band behind them as before. Followed from the strip's Compose state (it only
        // changes on a fold / unfold or a new model; nothing runs while the page is idle).
        com.fahadali.lumora.ui.common.TopProtectionView.of(binding.shellRoot)?.let { protection ->
            strip.mark.onSpot = protection::setMark
            lifecycleScope.launch {
                androidx.compose.runtime.snapshotFlow { stripHoldsOnlyAvatar(strip.bar) }
                    .collect { protection.setStripLight(it) }
            }
        }
        // The profile button at the bottom (W4-PROFILE): an M3E FAB menu over the bar whose items go
        // through the strip's own click path (onTopAction); long-press = Top bar buttons, as the avatar.
        profileBottom = ShellProfilePlacement.isBottom(settings.prefs)
        fab = ShellProfileFab(
            binding.shellProfileFab,
            binding.floatingTabBar,
            onAction = ::onTopAction,
            onLongPress = { ChipEditor.show(this) },
        )
        // Notices sit above the FAB and the download pill (Hud's optional extra lift, kept on the bar's
        // view), and line up with the pill's column while it is up (round 1 critics: centred above an
        // end-aligned pill, the two stood staggered).
        com.fahadali.lumora.ui.common.Hud.setExtraLift(
            binding.floatingTabBar,
            object : com.fahadali.lumora.ui.common.Hud.ExtraLift {
                override fun px(barTopInWindow: Int): Int =
                    maxOf(fab.liftOver(barTopInWindow), if (::pill.isInitialized) pill.liftOver(barTopInWindow) else 0)

                override fun column(): com.fahadali.lumora.ui.common.Hud.NoticeColumn? =
                    if (::pill.isInitialized) pill.noticeColumn() else null
            },
        )
        lifecycleScope.launch { topBar.state.collect { renderTop(it) } }
        // The profile button wears the page's light ([profileLight], letterTint): repainted when the palette changes
        // (the target palette only, not the cross-fade's frames).
        lifecycleScope.launch {
            com.fahadali.lumora.ui.lumen.LumenHost.of(this@MainActivity).palette.collect {
                if (listsReady && activePlaylist.value != null) updateMenu()
            }
        }
        // Top bar buttons saved (the editor survives a fold): the strip is rebuilt.
        supportFragmentManager.setFragmentResultListener(ChipEditor.KEY_RESULT, this) { _, _ -> updateMenu() }
        // The strip tucks away with the bottom bar while scrolling down through content, in every
        // mode ("Shrink to icons" / "Collapse to one" fold only the bar: a strip left in place sat
        // alone in an empty band over hard-cut posters, round 4 critics).
        FloatingBarHider.of(binding.floatingTabBar).let { h ->
            h.onHiddenChanged = {
                strip.setScrollHidden(it)
                // The FAB leaves with a bar that slides away; with one that shrinks or collapses it moves
                // on the bar's own fold (FabFollow). The rail stays, and so does the FAB there.
                fab.setBarHidden(it && !h.shrinkMode && !h.railed)
                if (::edge.isInitialized) edge.setBarAway(it && !h.shrinkMode)
            }
            h.compact = { on -> if (::tabBar.isInitialized) tabBar.setCompact(on) }
        }
        searchPill = com.fahadali.lumora.ui.common.SearchPill(
            this,
            onQuery = { searchQuery.value = it },
            onClose = {
                strip.setSuppressed(false)
                searchQuery.value = ""
                select(sectionBeforeSearch, fromUser = false)
            },
        )

        // One source of truth: null = the table hasn't answered yet, so "loaded" and the list can
        // never disagree (they used to, for one frame, and released the splash on an empty Home).
        val raw = repo.observePlaylists().stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        rawPlaylists = raw
        playlists = raw.map { it.orEmpty() }.stateIn(lifecycleScope, SharingStarted.Eagerly, emptyList())
        playlistsLoaded = raw.map { it != null }.stateIn(lifecycleScope, SharingStarted.Eagerly, false)
        hasNoPlaylists = raw.map { it != null && it.isEmpty() }.stateIn(lifecycleScope, SharingStarted.Eagerly, false)
        activePlaylist = combine(playlists, settings.activePlaylistFlow()) { list, id ->
            // A fallback stays in the source the user was in: `list.firstOrNull()` dropped someone
            // whose Stremio profile had just been deleted into the oldest IPTV playlist.
            val chosen = com.fahadali.lumora.data.ActivePlaylistResolver.resolve(
                list = list,
                storedId = id,
                lastProfileId = app.stremioProfiles.lastProfile,
                lastIptvId = settings.prefs.getLong(KEY_LAST_IPTV, -1),
                wasStremio = id == app.stremioProfiles.lastProfile,
            )
            // Agree with the rest of the app about what is active, but never let a fallback
            // overwrite which row the user last chose in each source (that is applySourceMode's job).
            if (chosen != null && chosen.id != id) settings.activePlaylistId = chosen.id
            chosen
        }.stateIn(lifecycleScope, SharingStarted.Eagerly, null)

        lifecycleScope.launch { runCatching { repo.purgePlaceholders() } }
        // A Stremio sign-in started from "Who's watching?" ended (the dialog survives a fold).
        supportFragmentManager.setFragmentResultListener(com.fahadali.lumora.ui.stremio.StremioLinkDialog.KEY_RESULT, this) { _, b ->
            profilePicker.afterSignIn(b)
        }
        // A locked profile's PIN before an addon link installs into it (the dialog survives a fold,
        // so the link travels in the dialog's own purpose). "Who's watching?" asks its own PINs.
        supportFragmentManager.setFragmentResultListener(com.fahadali.lumora.ui.settings.PinDialog.KEY_PROFILE_RESULT, this) { _, b ->
            val pd = com.fahadali.lumora.ui.settings.PinDialog
            val purpose = b.getString(pd.RESULT_PURPOSE).orEmpty()
            if (!purpose.startsWith(PIN_FOR_LINK)) return@setFragmentResultListener
            val id = b.getLong(pd.RESULT_PROFILE, -1)
            if (b.getString(pd.RESULT_EVENT) != pd.EVENT_UNLOCKED || id <= 0) return@setFragmentResultListener
            lifecycleScope.launch {
                repo.getPlaylist(id)?.let { installUnlocked(it, purpose.removePrefix(PIN_FOR_LINK)) }
            }
        }
        // The IPTV playlist sheet (the avatar): what was picked, after a fold too (the sheet is built
        // from the app's state and answers here, never through a callback of the screen that opened it).
        supportFragmentManager.setFragmentResultListener(ProfileSwitchSheet.KEY_RESULT, this) { _, b -> onProfileSwitch(b) }
        // A stremio:// link's "Install in…" / "Add addon?" (the link and the profiles travel in the
        // dialog's own payload, so its answer still installs after a fold).
        // The pick only chooses the profile: "Add addon?" still asks before anything is installed
        // (a mis-tap on a Kids row must not install an outside link there).
        supportFragmentManager.setFragmentResultListener(REQUEST_LINK_PROFILE, this) { _, b ->
            val index = b.getInt(ChoiceDialogFragment.KEY_INDEX, -1)
            val id = b.getLongArray(LINK_PROFILES)?.getOrNull(index) ?: return@setFragmentResultListener
            val name = b.getStringArray(LINK_NAMES)?.getOrNull(index).orEmpty()
            val link = b.getString(LINK_URL) ?: return@setFragmentResultListener
            confirmLink(link, id, name)
        }
        supportFragmentManager.setFragmentResultListener(REQUEST_LINK_CONFIRM, this) { _, b ->
            if (!b.getBoolean(ConfirmDialogFragment.KEY_CONFIRMED)) return@setFragmentResultListener
            val id = b.getLongArray(LINK_PROFILES)?.firstOrNull() ?: return@setFragmentResultListener
            installFromLink(id, b.getString(LINK_URL))
        }
        // "Set up <name>" ended (P42): the picker says what happened under the profiles, where it
        // can be seen (a notice sits under that page); without the picker, a plain notice.
        supportFragmentManager.setFragmentResultListener(ProfileSetupDialog.KEY_RESULT, this) { _, b ->
            if (!profilePicker.afterSetup(b)) {
                b.getString(ProfileSetupDialog.RESULT_MESSAGE)?.let { com.fahadali.lumora.ui.common.Hud.show(this, it) }
            }
        }
        val savedSection = savedInstanceState?.getInt(STATE_SECTION)
        fun restorable(id: Int?) = id?.takeIf { it != R.id.nav_search_results && com.fahadali.lumora.ui.settings.SettingsActivity.pageForNav(it) == null }
        current = restorable(savedSection)
            // Search was open: the page it was opened from (search comes back over it, see restoreOverlays).
            ?: restorable(savedInstanceState?.getInt(STATE_BEFORE_SEARCH)).takeIf { savedSection == R.id.nav_search_results }
            ?: R.id.nav_home
        setupTabBar()
        // The download pill (W6-DLVISIBLE): over the bar, under the FAB; a tap opens Downloads.
        pill = ShellDownloadPill(
            binding.shellDownloadPill, binding.floatingTabBar, tabBar, fab, lifecycleScope,
            onOpen = { id -> openDownloads(id) },
            // The pill started or stopped speaking for the page: the profile's ring goes or comes.
            onRingChanged = { if (topBar.value.download != downloadRing) topBar.update { it.copy(download = downloadRing) } },
        )
        edge.onBottomInset { pill.setBottomInset(it) }
        select(current, fromUser = false)
        window.decorView.viewTreeObserver.addOnGlobalLayoutListener { syncCovered() }
        if (savedInstanceState == null) {
            // Opened from an addon "Install" link: go straight to that, no platform question.
            val fromLink = intent?.data?.scheme.equals("stremio", true)
            if (!fromLink && settings.prefs.getBoolean(KEY_ASK_SOURCE, true)) {
                // Keep explicit launch choices and PIN gates synchronous. A cold empty StateFlow
                // is not a first run, so wait for Room before skipping the default chooser.
                // Two seconds, then the chooser: Room failing to open must not hold the splash.
                if (settings.prefs.contains(KEY_ASK_SOURCE) || (lastWasStremio() && lastProfileLocked())) {
                    chooser.show()
                    releaseSplashNow()
                } else lifecycleScope.launch {
                    val loaded = StartupSourceRules.awaitPlaylists(raw)
                    when (StartupSourceRules.next(
                        playlists = loaded,
                        activeId = settings.activePlaylistId,
                        isLocked = { app.profileLock.isLocked(it) },
                        askProfile = settings.prefs.getBoolean(KEY_ASK_PROFILE, false),
                    )) {
                        StartupSourceRules.Next.CHOOSER -> {
                            chooser.show()
                            releaseSplashNow()
                        }
                        StartupSourceRules.Next.PROFILE_PICKER -> {
                            profilePicker.show()
                            releaseSplashNow()
                        }
                        // One active unlocked source: Home releases the splash once its rows are up.
                        StartupSourceRules.Next.HOME -> Unit
                    }
                }
            } else if (lastWasStremio() && (lastProfileLocked() || (!fromLink && settings.prefs.getBoolean(KEY_ASK_PROFILE, false)))) {
                // A family phone: "Who's watching?" at every start, without the IPTV / Stremio question.
                // And a locked profile never opens without its PIN, whatever those two settings say
                // (it used to, once the start-up questions were turned off). Back: the chooser, then out.
                profilePicker.show()
                releaseSplashNow()
            }
            handleLink(intent)
            takeShortcut(intent)
            // Off the start's own work: the launcher's list can wait.
            binding.root.postDelayed({ if (!isDestroyed) lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) { IconShortcuts.publish(this@MainActivity) } }, 4_000)
        } else {
            restoreOverlays(savedInstanceState)
            // Back after the process was killed: the same gate as a cold start. Never on a fold.
            if (newProcess) gateLockedProfile()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::searchPill.isInitialized && searchPill.isOpen) {
                    searchPill.close()
                    return
                }
                if (profilePicker.isShowing) {
                    // Mid-switch the picker IS the loading screen: Back would leave it over a
                    // profile that is already opening.
                    if (profilePicker.isLoading) return
                    // Opened from the avatar chip: just close it again.
                    if (profilePicker.canDismiss) {
                        profilePicker.dismiss()
                        return
                    }
                    // Opened at launch: back to the IPTV / Stremio choice (a wrong pick shouldn't exit).
                    profilePicker.dismiss()
                    chooser.show()
                    return
                }
                // Sub-sections go back to the tab that opened them, tabs go back to Home. (Settings,
                // Playlists and Addons are Settings pages of their own: their Back is theirs.)
                val up = when (current) {
                    // Back where the guide was opened from (Library has it too), else Live TV.
                    R.id.nav_guide -> openedFrom[R.id.nav_guide]?.takeIf { it != R.id.nav_guide } ?: R.id.nav_live
                    R.id.nav_movie_categories -> R.id.nav_movies
                    R.id.nav_series_categories -> R.id.nav_series
                    R.id.nav_home -> null
                    else -> R.id.nav_home
                }
                // At Home: leave like the system would, without switching this callback off (after
                // returning to the app it used to stay off, so Back exited from any page).
                if (up != null) select(up) else moveTaskToBack(true)
            }
        })

        // Lumora closed during "Setting up…" opened on a nearly empty Home until somebody pulled it down:
        // a source that never finished its first load, and didn't fail either, gets it again.
        if (savedInstanceState == null) lifecycleScope.launch {
            val open = settings.activePlaylistId.takeIf { it > 0 }?.let { app.database.playlists().get(it) } ?: return@launch
            if (FirstLoad.cutShort(open)) com.fahadali.lumora.work.RefreshScheduler.refreshNow(
                this@MainActivity, open.id, requiresNetwork = !com.fahadali.lumora.work.RefreshScheduler.isLocal(open.source),
            )
        }

        // First import of a playlist: a calm "Setting up…" screen instead of an empty Home, then the
        // finished pages zoom in (same entrance as a profile switch).
        var importing = false
        // "Continue without it" was tapped for this playlist: not again when the connection returns.
        var skipped: Long? = null
        lifecycleScope.launch {
            // `importing` lives OUTSIDE repeatOnLifecycle: backgrounding the app during a first
            // import cancelled the collector and reset the flag, so when it restarted the "!now &&
            // importing" branch never ran and the curtain stayed up for good.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                activePlaylist.flatMapLatest { p ->
                    if (p == null) flowOf(Triple(null, false, false))
                    // Waiting for a connection: what the refresh's own work says (W1-D), not a guess.
                    else combine(refreshing, com.fahadali.lumora.work.RefreshScheduler.observeState(this@MainActivity, p.id)) { busy, st ->
                        Triple(p, p.updatedAt == 0L && p.id in busy, st is com.fahadali.lumora.work.RefreshScheduler.RefreshState.Waiting && st.noNetwork)
                    }
                }
                    .collect { (p, now, offline) ->
                        // A local file needs no network, but an online playlist can't finish without
                        // one, and the curtain simply sat there for ever. It follows the connection
                        // both ways while it is up.
                        fun showImporting() = curtain.show(
                            getString(R.string.importing_playlist, p?.name.orEmpty()),
                            getString(R.string.importing_hint),
                        )
                        fun showWaiting() = curtain.show(
                            getString(R.string.curtain_waiting_network),
                            getString(R.string.curtain_waiting_hint),
                            getString(R.string.curtain_continue_offline),
                        ) {
                            importing = false
                            skipped = p?.id
                            curtain.hide { playEntrance() }
                        }
                        // Also over the curtain of a switch: that one has nothing to wait for then ([liftCurtain]).
                        if (now && !importing && p?.id != skipped) {
                            importing = true
                            if (offline) showWaiting() else showImporting()
                        } else if (now && importing && curtain.isShowing) {
                            if (offline) showWaiting() else showImporting()
                        } else if (!now && importing) {
                            importing = false
                            warmUp { curtain.hide { playEntrance() } }
                        }
                    }
            }
        }
        // What the first import is doing, in the hint's place while the curtain is up for it.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                activePlaylist.map { it?.id }.distinctUntilChanged()
                    .flatMapLatest { id -> if (id == null) flowOf(null) else com.fahadali.lumora.data.ImportProgress.of(id) }
                    .collect { step ->
                        if (step != null && importing && curtain.isShowing) {
                            curtain.progress(com.fahadali.lumora.data.ImportProgress.line(this@MainActivity, step), step.fraction)
                        }
                    }
            }
        }
        // THIS profile's downloads (W6-DLVISIBLE): the pill, the strip's ring and its Downloads
        // button. Downloads.summaryFor moves only on counts and whole percents; sampled on top so
        // the shell takes at most ~2 updates a second (a state change goes through at once).
        // Waiting for Wi-Fi isn't running (R2-06): the summary follows Wi-Fi only and the network.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val downloads = app.downloads
                val summaries = activePlaylist.map { it?.id }.distinctUntilChanged().flatMapLatest { id ->
                    if (id == null) flowOf(com.fahadali.lumora.data.download.DownloadSummary.EMPTY) else downloads.summaryFor(id)
                }
                com.fahadali.lumora.ui.m3e.components.LumoraDownloadTicks.sampled(summaries) { s ->
                    listOf(s.active, s.waitingForWifi, s.paused, s.failed, s.done, s.hasAny, s.fraction == null)
                }.collect { s -> onDownloadSummary(s) }
            }
        }
        // A download failed: this screen says every failure itself while it is started (it is the
        // DownloadNoticeHost): the pill for this profile's, else the "Couldn't download" notice
        // (DownloadPillRules.failureBy). A finished one is Downloads' own "Downloaded" notice.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.downloads.events.collect { e -> onDownloadEvent(e) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                activePlaylist.collect { p ->
                    applySourceMode(p)
                }
            }
        }
        // No playlist at all: nothing to browse in Movies / Series either, so the bar is the same
        // four tabs as a playlist whose first update failed (round 3 critics: the no-playlist Home
        // showed five with More, the failed one four). A playlist added later brings them back
        // through applySourceMode's kinds.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                hasNoPlaylists.collect { none ->
                    if (!none || !::tabBar.isInitialized) return@collect
                    tabBar.setTabVisible(R.id.nav_movies, false)
                    tabBar.setTabVisible(R.id.nav_series, false)
                    if (current == R.id.nav_movies || current == R.id.nav_series) select(R.id.nav_home, fromUser = false)
                }
            }
        }

        // Notification permission is asked when first needed (download / reminder), not at launch.
    }

    /** The desk is gone (W2-SHELL): nothing of ours covers a stage. Kept for the desk's stage page until W2-SWEEP. */
    fun stageCovered(): Boolean = true

    /** The desk is gone (W2-SHELL): there is no stage trailer to hold. Navigator still calls it. */
    fun holdStageTrailer() = Unit

    // ── IPTV / Stremio ──────────────────────────────────────────────────────────

    /** The app was last in a Stremio profile (the stored playlist is the last profile). */
    private fun lastWasStremio(): Boolean {
        val last = app.stremioProfiles.lastProfile
        return last > 0 && settings.activePlaylistId == last
    }

    /** That last profile is locked with a PIN. */
    private fun lastProfileLocked(): Boolean = app.profileLock.isLocked(app.stremioProfiles.lastProfile)

    /**
     * Restored in a new process into a locked profile: "Who's watching?" first, as at launch (Back:
     * the chooser, never the profile). Restored overlays stay: the IPTV / Stremio question already
     * leads through the picker, and a picker restored from the avatar chip becomes the launch one,
     * whose Back doesn't drop into the profile.
     */
    private fun gateLockedProfile() {
        if (!lastWasStremio() || !lastProfileLocked()) return
        if (chooser.isShowing) return
        if (profilePicker.isShowing && profilePicker.shownFrom == ProfilePicker.Origin.LAUNCH) return
        profilePicker.show(ProfilePicker.Origin.LAUNCH, animate = false)
        releaseSplashNow()
    }

    /** Set by a relock intent that arrived before onStart (onNewIntent comes first on a stopped screen). */
    private var relockAsked = false

    /**
     * Back after Settings › Parental controls › "Ask for the PIN again"'s time away (P40): the
     * gate. "Who's watching?" goes up over the page at once, opaque (no frame of the profile's Home
     * shows first), as the launch one (Back: the IPTV / Stremio question, then out), with the open
     * profile's PIN asked straight away; Cancel leaves the picker to choose someone else. Never on
     * a fold (LumoraApp only asks after real time away), and never twice: the IPTV / Stremio
     * question leads through the picker anyway, and a picker already up just becomes the gate.
     */
    private fun relock() {
        if (!lastWasStremio() || !lastProfileLocked()) return
        if (chooser.isShowing) return
        profilePicker.gate(app.stremioProfiles.lastProfile)
    }

    private val chooserLazy = lazy { SourceChooser(this) { stremio, remember -> useSource(stremio, remember) } }
    private val chooser: SourceChooser by chooserLazy

    /** Switch what the app shows: IPTV playlists, or the Stremio-addons source. */
    fun useSource(stremio: Boolean, remember: Boolean = false) {
        if (remember) settings.prefs.edit().putBoolean(KEY_ASK_SOURCE, false).apply()
        if (!stremio) {
            val last = settings.prefs.getLong(KEY_LAST_IPTV, -1)
            val iptv = playlists.value.filterNot { it.isStremio }
            val target = iptv.firstOrNull { it.id == last } ?: iptv.firstOrNull()
            if (target == null) dialogs.showAddChooser() else {
                val there = target.id == activePlaylist.value?.id
                switchPlaylist(target.id)
                // The page was ready under the question: nothing lifts, so it is said here.
                if (there) startOnLast()
            }
            return
        }
        // Stremio: "Who's watching?" first (Netflix / Nuvio style).
        profilePicker.show()
        releaseSplashNow()
    }

    private val profilePickerLazy = lazy { ProfilePicker(this) { p, avatar -> enterStremioProfile(p, avatar) } }
    private val profilePicker: ProfilePicker by profilePickerLazy

    /** Opens a Stremio profile: its own addons, sign-in, library and Continue watching. */
    private fun enterStremioProfile(p: com.fahadali.lumora.data.db.PlaylistEntity, avatar: ProfileFlight.Start? = null) {
        app.stremioProfiles.lastProfile = p.id
        // "Who's watching?" stays up while the profile loads behind it; then, in one move, the picker
        // falls away, Home zooms out into view and the avatar flies straight into the chip's button.
        switchPlaylist(p.id) {
            // A profile always opens on its Home (not on whatever page the switch started from).
            if (current != R.id.nav_home) select(R.id.nav_home, fromUser = false)
            updateMenu()
            // The strip's avatar stays empty from the start: it showed for a moment, vanished when the
            // flight began, then came back on landing.
            if (avatar != null) hideProfileLanding(true)
            profilePicker.dismiss()
            playEntrance()
            binding.root.postDelayed({
                if (avatar != null) {
                    flight.fly(avatar, profileLanding(), hideLanding = { hideProfileLanding(it) })
                }
            }, 60)
        }
        if (p.updatedAt == 0L) com.fahadali.lumora.work.RefreshScheduler.refreshNow(this, p.id)
        // First time in this profile and not signed in: offer to bring a Stremio account's addons over.
        val offered = stremioOfferedKey(p.id)
        if (app.stremioFor(p.id).accountEmail == null && !settings.prefs.getBoolean(offered, false)) {
            settings.prefs.edit().putBoolean(offered, true).apply()
            com.fahadali.lumora.ui.stremio.AddonsFragment.promptSignIn(this, lifecycleScope)
        }
    }

    private var kindsJob: kotlinx.coroutines.Job? = null

    private fun applySourceMode(p: com.fahadali.lumora.data.db.PlaylistEntity?) {
        val stremio = p?.isStremio == true
        if (p != null && !stremio && settings.prefs.getLong(KEY_LAST_IPTV, -1) != p.id) {
            settings.prefs.edit().putLong(KEY_LAST_IPTV, p.id).apply()
            // The On now widget shows this playlist's favourites.
            com.fahadali.lumora.ui.widget.OnNowWidget.refreshAll(this)
        }
        if (p != null && stremio) app.stremioProfiles.lastProfile = p.id
        // Stremio: Live TV only for a profile with TV / channel catalogs (see the kinds below).
        if (::tabBar.isInitialized) tabBar.setTabVisible(R.id.nav_live, !stremio)
        if (stremio && current == R.id.nav_guide) select(R.id.nav_home, fromUser = false)
        updateMenu()
        // A live-only playlist has no films or episodes: those tabs opened on an empty page.
        kindsJob?.cancel()
        kindsJob = p?.let { playlist ->
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    repo.observeKinds(playlist.id).collect { kinds ->
                        if (!::tabBar.isInitialized) return@collect
                        fun has(kind: String) = kinds.any { it.kind == kind && it.count > 0 }
                        val movies = has(com.fahadali.lumora.data.db.Kind.MOVIE)
                        val series = has(com.fahadali.lumora.data.db.Kind.SERIES)
                        // A Stremio TV addon's channels were imported and then unreachable.
                        val live = !playlist.isStremio || has(com.fahadali.lumora.data.db.Kind.LIVE)
                        tabBar.setTabVisible(R.id.nav_movies, movies)
                        tabBar.setTabVisible(R.id.nav_series, series)
                        tabBar.setTabVisible(R.id.nav_live, live)
                        if ((current == R.id.nav_movies && !movies) || (current == R.id.nav_series && !series) || (current == R.id.nav_live && !live)) {
                            select(R.id.nav_home, fromUser = false)
                        }
                    }
                }
            }
        }
    }

    /**
     * stremio://…/manifest.json links (the "Install" buttons on addon sites), handed over by
     * StremioLinkActivity. Into which profile: with none yet, one is made (the link used to install
     * into a profile that didn't exist); with several, the user picks (the one in use ticked) and
     * "Add addon?" then asks before installing there; with one, "Add addon?" asks first.
     *
     * The kit's fold-safe dialogs (ChoiceDialogFragment / ConfirmDialogFragment): the link and the
     * profiles' ids travel in their payload, and the answer comes back on [REQUEST_LINK_PROFILE] /
     * [REQUEST_LINK_CONFIRM], which onCreate listens for, so a fold in between still installs. The
     * intent's data is cleared at once: coming back after a fold never offers the link twice.
     */
    private fun handleLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (!data.scheme.equals("stremio", true)) return
        // Once: coming back after a fold must not offer it again.
        intent.data = null
        val link = data.toString()
        lifecycleScope.launch {
            val profiles = repo.stremioProfiles().ifEmpty { listOf(repo.ensureStremioPlaylist()) }
            val inUse = profiles.indexOfFirst { it.id == app.stremioProfiles.lastProfile }.coerceAtLeast(0)
            val payload = Bundle().apply {
                putString(LINK_URL, link)
                putLongArray(LINK_PROFILES, profiles.map { it.id }.toLongArray())
                putStringArray(LINK_NAMES, profiles.map { it.name }.toTypedArray())
            }
            // A link that came while the screen was stopped (onNewIntent): asked once it is back.
            lifecycle.withStarted {
                val fm = supportFragmentManager
                if (fm.isStateSaved) return@withStarted
                if (profiles.size > 1) {
                    ChoiceDialogFragment.newInstance(
                        REQUEST_LINK_PROFILE, getString(R.string.link_install_in), profiles.map { it.name }, inUse, payload,
                    ).show(fm, LINK_DIALOG_TAG)
                } else {
                    confirmLink(link, profiles[0].id, profiles[0].name)
                }
            }
        }
    }

    /**
     * "Add addon?" for [link] into one profile ([profileId], [profileName]): with one profile it is
     * the only question, with several it follows the "Install in…" pick. Fold-safe like the pick:
     * the link and the id travel in the payload and the answer comes back on [REQUEST_LINK_CONFIRM].
     */
    private fun confirmLink(link: String, profileId: Long, profileName: String) {
        val fm = supportFragmentManager
        if (fm.isStateSaved) return
        val host = runCatching { android.net.Uri.parse(link.replaceFirst("stremio://", "https://")).host }.getOrNull() ?: link
        val payload = Bundle().apply {
            putString(LINK_URL, link)
            putLongArray(LINK_PROFILES, longArrayOf(profileId))
        }
        ConfirmDialogFragment.newInstance(
            REQUEST_LINK_CONFIRM, getString(R.string.addon_add), getString(R.string.link_install_one, host, profileName),
            getString(R.string.addon_install), payload,
        ).show(fm, LINK_DIALOG_TAG)
    }

    /** The link's dialog answered: [profileId] (read again: it may have changed meanwhile), then [installOrAskPin]. */
    private fun installFromLink(profileId: Long, link: String?) {
        if (link.isNullOrBlank()) return
        lifecycleScope.launch {
            val profile = repo.getPlaylist(profileId)?.takeIf { it.isStremio } ?: return@launch
            installOrAskPin(profile, link)
        }
    }

    /**
     * A locked profile that isn't the one open (or is, but still behind "Who's watching?") asks its
     * PIN before a link installs into it: the PIN dialog survives a fold and carries the link. That
     * comes first; then [installUnlocked].
     */
    private fun installOrAskPin(profile: com.fahadali.lumora.data.db.PlaylistEntity, link: String) {
        val open = settings.activePlaylistId == profile.id && !profilePicker.isShowing
        if (app.profileLock.isLocked(profile.id) && !open) {
            val fm = M3eDialogFragment.managerOf(this) ?: return
            M3eDialogFragment.show(
                fm,
                com.fahadali.lumora.ui.settings.PinDialog.forProfile(
                    com.fahadali.lumora.ui.settings.PinDialog.MODE_UNLOCK, profile.id, PIN_FOR_LINK + link,
                    getString(R.string.profile_pin_enter, profile.name),
                ),
                com.fahadali.lumora.ui.settings.PinDialog.TAG,
            )
            return
        }
        installUnlocked(profile, link)
    }

    /**
     * Past the profile's own PIN. With a parental PIN set, a stremio:// link no longer installs on a
     * plain confirm (R2-13): it opens "Add addon" with the link in it, for that profile, which asks
     * the parental PIN itself (R3-05; until then it shows the link to install). Without one, as
     * before.
     */
    private fun installUnlocked(profile: com.fahadali.lumora.data.db.PlaylistEntity, link: String) {
        if (com.fahadali.lumora.data.ParentalPin(this).isSet) {
            // Never past the PIN: if the dialog can't open (the screen is going), nothing installs.
            com.fahadali.lumora.ui.stremio.InstallAddonDialog.show(this, link, profile.id)
            return
        }
        installLink(profile, link)
    }

    private fun installLink(profile: com.fahadali.lumora.data.db.PlaylistEntity, link: String) {
        com.fahadali.lumora.ui.common.Hud.show(this, R.string.addon_installing)
        lifecycleScope.launch {
            try {
                val addon = app.stremioFor(profile.id).install(link)
                com.fahadali.lumora.ui.stremio.AddonsFragment.reload(this@MainActivity, profile.id)
                // Where it went, and the way there when that isn't where we are (IPTV, another profile).
                val text = getString(R.string.link_installed_in, addon.manifest.name, profile.name)
                if (activePlaylist.value?.id == profile.id) com.fahadali.lumora.ui.common.Hud.show(this@MainActivity, text)
                // "Open" goes in the way a tap on its tile does: the PIN first when it is locked.
                else com.fahadali.lumora.ui.common.Hud.show(this@MainActivity, text, getString(R.string.open)) { profilePicker.openProfile(profile) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.fahadali.lumora.ui.common.Hud.show(this@MainActivity, getString(R.string.addon_failed, e.message ?: e.javaClass.simpleName), long = true)
            }
        }
    }

    /**
     * Folding / unfolding recreates this screen: what was over the page comes back as it was, with
     * no entrance (the IPTV / Stremio question, "Who's watching?", the profile editor, search with
     * its words).
     */
    private fun restoreOverlays(saved: Bundle) {
        sectionBeforeSearch = saved.getInt(STATE_BEFORE_SEARCH, R.id.nav_home)
        when {
            saved.getBoolean(STATE_PICKER) -> {
                val from = runCatching { ProfilePicker.Origin.valueOf(saved.getString(STATE_PICKER_FROM).orEmpty()) }.getOrDefault(ProfilePicker.Origin.LAUNCH)
                profilePicker.show(from, animate = false)
                releaseSplashNow()
            }
            saved.getBoolean(STATE_CHOOSER) -> {
                chooser.show(animate = false)
                releaseSplashNow()
            }
        }
        profilePicker.restoreState(saved)
        if (saved.getBoolean(STATE_SEARCH)) {
            val q = saved.getString(STATE_QUERY).orEmpty()
            val typing = saved.getBoolean(STATE_TYPING)
            // After the first layout: the pill grows to the content's width.
            binding.root.post {
                startSearch(typing, fromUser = false)
                if (q.isNotEmpty()) searchPill.setQuery(q)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // "Ask for the PIN again" from a page on top (LumoraApp closed it with CLEAR_TOP): the gate,
        // once started (a dialog can't be shown on a stopped screen).
        if (intent.getBooleanExtra(EXTRA_RELOCK, false)) {
            intent.removeExtra(EXTRA_RELOCK)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                app.takeRelock()
                relock()
            } else relockAsked = true
        }
        handleLink(intent)
        takeShortcut(intent)
        // From a Settings page: switch source / go Home (the settings pages above are closed).
        if (intent.hasExtra(EXTRA_USE_SOURCE)) useSource(stremio = intent.getBooleanExtra(EXTRA_USE_SOURCE, false))
        else if (intent.getBooleanExtra(EXTRA_GO_HOME, false)) select(R.id.nav_home, fromUser = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SECTION, current)
        // What is over the page, for a fold (restoreOverlays).
        outState.putBoolean(STATE_CHOOSER, chooser.isShowing)
        outState.putBoolean(STATE_PICKER, profilePicker.isShowing)
        outState.putString(STATE_PICKER_FROM, profilePicker.shownFrom.name)
        profilePicker.saveState(outState)
        outState.putInt(STATE_BEFORE_SEARCH, sectionBeforeSearch)
        if (::searchPill.isInitialized && searchPill.isOpen) {
            outState.putBoolean(STATE_SEARCH, true)
            outState.putString(STATE_QUERY, searchPill.query)
            outState.putBoolean(STATE_TYPING, searchPill.isTyping)
        }
        com.fahadali.lumora.ui.lumen.LumenHost.of(this).save(outState)
    }

    override fun onStart() {
        // LumoraApp decides "Ask for the PIN again" inside this (onActivityStarted).
        super.onStart()
        // Downloads waiting in the queue carry on when the app is opened (W1-E).
        app.downloads.kickIfQueued(this)
        if (app.takeRelock() || relockAsked) {
            relockAsked = false
            relock()
        }
    }

    override fun onPause() {
        // A glide or a slide still settling ends in its place, while a page can still be switched to.
        if (::tabBar.isInitialized) tabBar.finishGlide()
        pages.stop()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        // A title opened from the results (or the app left): back here, the keyboard is not thrown up
        // again. A fold keeps what was being typed (onSaveInstanceState runs after this).
        if (::searchPill.isInitialized && !isChangingConfigurations) searchPill.rest()
    }

    // ── Navigation ──────────────────────────────────────────────────────────────

    private fun setupTabBar() {
        tabBar = LumoraNavigationBar(
            binding.floatingTabBar,
            listOf(
                // Lumora's own icons (tools/icons/tab_icons.py): the line at rest, solid when selected;
                // the last two are the Material ones Settings > Appearance > Tab icons still offers.
                // Search is a tab like the others (docs/DESIGN_ONE_SYSTEM.md 4): it opens the field.
                LumoraNavigationBar.Item(
                    R.id.nav_home, R.drawable.ic_lumora_tab_home, R.string.nav_home, R.drawable.ic_lumora_tab_home_filled,
                    R.drawable.ic_material_tab_home, R.drawable.ic_material_tab_home_filled,
                ),
                LumoraNavigationBar.Item(
                    R.id.nav_live, R.drawable.ic_lumora_tab_live, R.string.tab_live, R.drawable.ic_lumora_tab_live_filled,
                    R.drawable.ic_material_tab_live, R.drawable.ic_material_tab_live_filled,
                ),
                LumoraNavigationBar.Item(
                    R.id.nav_movies, R.drawable.ic_lumora_tab_movie, R.string.tab_movies, R.drawable.ic_lumora_tab_movie_filled,
                    R.drawable.ic_material_tab_movie, R.drawable.ic_material_tab_movie_filled,
                ),
                LumoraNavigationBar.Item(
                    R.id.nav_series, R.drawable.ic_lumora_tab_series, R.string.tab_series, R.drawable.ic_lumora_tab_series_filled,
                    R.drawable.ic_material_tab_series, R.drawable.ic_material_tab_series_filled,
                ),
                LumoraNavigationBar.Item(
                    R.id.nav_library, R.drawable.ic_lumora_tab_library, R.string.library, R.drawable.ic_lumora_tab_library_filled,
                    R.drawable.ic_material_tab_library, R.drawable.ic_material_tab_library_filled,
                ),
                LumoraNavigationBar.Item(
                    R.id.nav_search, R.drawable.ic_lumora_tab_search, R.string.search, R.drawable.ic_lumora_tab_search_filled,
                    R.drawable.ic_material_tab_search,
                ),
            ),
        )
        tabBar.onSelect = { select(it) }
        tabBar.pager = barPages
        // Search tapped again: to typing (the first tap only shows the page); the others scroll up.
        tabBar.onHold = { id, at -> TabPlaces.show(this, id, at, !tabBar.isRail, activePlaylist.value, places) }
        tabBar.onReselect = { if (it == R.id.nav_search) startSearch(typing = true) else reselected() }
        // Seated on the bottom edge: the bar grows by the gesture bar (the activity's insets, handed
        // to the bar's Compose state: no insets listener on its ComposeView).
        edge.onBottomInset { inset -> tabBar.setBottomInset(inset) }
    }

    /** Where a held tab's places lead ([TabPlaces]). */
    private val places = object : TabPlaces.Shell {
        override fun mood(m: com.fahadali.lumora.data.moods.Mood) = onHome { it.showMood(m) }
        override fun pickForMe() = onHome { it.openPickForMe() }
        override fun type() = startSearch(typing = true)
        override fun guide() = select(R.id.nav_guide)
        override fun speak() {
            startSearch(typing = false)
            binding.root.post { searchPill.speak() }
        }
    }

    /** Home on screen, then [run] on it. */
    private fun onHome(run: (com.fahadali.lumora.ui.home.HomeFragment) -> Unit) {
        select(R.id.nav_home)
        binding.root.post {
            if (!supportFragmentManager.isStateSaved) supportFragmentManager.executePendingTransactions()
            (supportFragmentManager.findFragmentByTag("section_${R.id.nav_home}") as? com.fahadali.lumora.ui.home.HomeFragment)?.takeIf { it.view != null }?.let(run)
        }
    }

    /** The app icon's shortcut: once nothing is over the page (the profile picker, a PIN, the loading curtain). */
    private fun takeShortcut(intent: Intent) {
        val to = intent.getStringExtra(IconShortcuts.EXTRA) ?: return
        intent.removeExtra(IconShortcuts.EXTRA)
        lifecycleScope.launch {
            // Something opens over the page a moment after the start: covered or not is only known then.
            kotlinx.coroutines.delay(400)
            while (pageCovered) kotlinx.coroutines.delay(200)
            lifecycle.withStarted {
                when (to) {
                    IconShortcuts.WATCHING -> select(R.id.nav_library)
                    IconShortcuts.PICK -> places.pickForMe()
                    IconShortcuts.SEARCH -> places.type()
                }
            }
        }
    }

    private fun tabFor(id: Int) = when (id) {
        R.id.nav_movie_categories -> R.id.nav_movies
        R.id.nav_series_categories -> R.id.nav_series
        R.id.nav_guide -> R.id.nav_live
        // The Search page lights the Search tab.
        R.id.nav_search_results -> R.id.nav_search
        else -> id
    }

    /** Hero-first pages: art (or the page's own big title) up under the status bar, edge to edge. */
    private fun isHeroPage(id: Int) =
        id == R.id.nav_home || id == R.id.nav_movies || id == R.id.nav_series || id == R.id.nav_search_results ||
            // Lumora: Library draws its own title on the colour field (no black One UI header).
            id == R.id.nav_library

    override fun goHome() = select(R.id.nav_home)

    /** Content is under the top strip (its band is in): answered from the strip's state. */
    override fun isHeaderCollapsed(): Boolean = ::strip.isInitialized && strip.bandShown > 0f

    /**
     * Where the strip's band ends (window px; 0 before the strip exists): a hero page fades its
     * showcase out as the card's bottom reaches it (HeroShowcaseHost.fadeUnder, 2026-10-30).
     *
     * P77 ([onArtBottom]): a hero page says where its art ends; once that has passed fully under
     * the strip, the protection's fade stretches past it over the next 24dp of scroll (a soft tail,
     * never over artwork). Only the section on screen counts, and only Home, Movies and Series.
     */
    val topBandBottom: Int get() = if (::strip.isInitialized) strip.bandBottom else 0

    /**
     * The strip shows nothing but the profile avatar: no back button, and its actions folded into
     * the avatar (or none). Read inside snapshotFlow: [b]'s fields are Compose state.
     */
    private fun stripHoldsOnlyAvatar(b: com.fahadali.lumora.ui.m3e.components.TopBarState): Boolean =
        b.nav == null && (b.anchor != null || strip.mark.page != 0) && (b.items.isEmpty() || (b.foldable && !b.expanded))

    override fun onArtBottom(page: Fragment, artBottomPx: Int) {
        if (!::strip.isInitialized || current !in BAND_PAGES) return
        if (page.tag != "section_$current" || page.isHidden) return
        val ramp = BAND_RAMP_DP * resources.displayMetrics.density
        strip.setHeroProgress(com.fahadali.lumora.ui.common.HeroBand.progress(strip.bandBottom, artBottomPx, ramp))
    }

    /** An own-title page's last report: its title's top at rest (window px) and its band (0..1). */
    private class OwnTitle(val topPx: Int, val progress: Float)

    /** The last [onOwnTitle] of each section (by tag): a page switched back to wears it at once. */
    private val ownTitles = HashMap<String, OwnTitle>()

    /**
     * A page that draws its own title at the top (an [OwnHeaderPage]: Live TV, the IPTV categories,
     * Library, the TV guide, Search's "Find something.") says where that title's top sits at rest
     * ([titleTopPx], window px) and how far its list has scrolled ([scrolledPx]). The shell's
     * resting fade then ends above the title (round 1 critics:
     * its 56dp ran down over "Live TV" and dulled it to a muddy gradient, the page's dullest text),
     * and the band comes in behind the strip over the first [BAND_RAMP_DP] of scroll, as the title
     * goes under it: the rows never run on under the strip's buttons with only a short fade. Only
     * the section on screen counts; each section's last report is kept for when it is shown again.
     */
    fun onOwnTitle(page: Fragment, titleTopPx: Int, scrolledPx: Int) {
        if (page !is OwnHeaderPage) return
        val tag = page.tag ?: return
        val ramp = BAND_RAMP_DP * resources.displayMetrics.density
        val progress = (scrolledPx / ramp).coerceIn(0f, 1f)
        // Past the ramp a scroll changes nothing: the same report, nothing made per frame.
        val last = ownTitles[tag]
        val report = if (last != null && last.topPx == titleTopPx && last.progress == progress) last
        else OwnTitle(titleTopPx, progress).also { ownTitles[tag] = it }
        if (!::strip.isInitialized || !::edge.isInitialized) return
        if (tag != "section_$current" || page.isHidden) return
        edge.restFadeEndPx = report.topPx
        strip.setHeroProgress(report.progress)
    }

    /** Settings' profile card: "Who's watching?" (Stremio) or the IPTV playlist sheet. */
    override fun openProfiles(): Boolean {
        showProfile()
        return true
    }

    /** Where the guide was opened from (Live TV or Library), so Back returns there. */
    private val openedFrom = mutableMapOf<Int, Int>()

    /** A select() that arrived after onSaveInstanceState; replayed in onPostResume. */
    private var pendingSelect: Pair<Int, Boolean>? = null

    override fun onPostResume() {
        super.onPostResume()
        pendingSelect?.let { (id, fromUser) -> pendingSelect = null; select(id, fromUser) }
    }

    fun select(id: Int, fromUser: Boolean = true) {
        if (id == R.id.nav_search) {
            startSearch(typing = false, fromUser = fromUser)
            return
        }
        // Fragment transactions can't be committed once the state is saved (the app is going away).
        if (supportFragmentManager.isStateSaved) {
            pendingSelect = id to fromUser
            return
        }
        // Settings (and Playlists / Addons) are their own pages (SettingsActivity): never a section.
        com.fahadali.lumora.ui.settings.SettingsActivity.pageForNav(id)?.let { page ->
            com.fahadali.lumora.ui.settings.SettingsActivity.open(this, page)
            return
        }
        val previous = current
        // Glide: a finger has already brought this page here (barPages.land): nothing left to move.
        val glided = landing
        // Anything else that changes the page ends a glide without its landing: the page on screen
        // is back in its place first (selecting it again must not leave it hidden).
        if (!glided) pages.restOn(previous)
        // Where the page being left stands, if it was itself still sliding in.
        val leaving = supportFragmentManager.findFragmentByTag("section_$previous")?.view
        val leavingX = if (pages.isSliding) leaving?.translationX ?: 0f else 0f
        pages.stop()
        // A page change never leaves the FAB menu open over the next page.
        if (::fab.isInitialized) fab.close()
        // From one tab to another with the bar at the bottom (Glide): the two pages slide side by side.
        // Along the rail, and into a tab's own sub page, the page settles in as before.
        val slides = previous != id && fromUser && !glided && ::tabBar.isInitialized && !tabBar.isRail && tabFor(id) != tabFor(previous)
        // Leaving search any other way than its back arrow (e.g. a tab tap): the pill slides out on its
        // page (what was typed goes once it is out of sight), or folds away where nothing slides.
        if (id != R.id.nav_search_results && ::searchPill.isInitialized && searchPill.isOpen) {
            if (slides) {
                searchPill.leave()
            } else {
                searchPill.close(notify = false, instant = glided)
                searchQuery.value = ""
            }
            strip.setSuppressed(false)
        }
        if (previous != id && id == R.id.nav_guide) openedFrom[id] = previous
        current = id
        val tag = "section_$id"
        // Tab switch = a crossfade of the whole screen: a picture of what was there fades away over
        // the new page. (Fading the new page in left the bare page colour showing — a bright flash —
        // and keeping the old page live underneath made it jump when the header came or went.)
        // 2026-10-28: no picture of the old page any more. Recording the whole page into a Picture and
        // rendering it to a bitmap cost ~15-50 ms on the main thread before every tab switch began
        // ("sluggish taps"). W5-MOTION: a user's tab tap slides the opaque page in (SectionMotion: translation
        // only, no full-screen alpha layer); the app's own switches rise from 40% (riseIn below).
        val rise = previous != id
        // A settle still waiting for its page's first frame belongs to the switch this one replaces.
        dropPendingMotion()
        val thisSwitch = ++switchCount
        // Never look a section up while an add is still pending (that created duplicates).
        supportFragmentManager.executePendingTransactions()
        // The section that will be on screen: the one kept, or the one made now. Its header decision
        // (below) reads this instance, not a tag lookup: the add has not run yet when it is new.
        val existing = supportFragmentManager.findFragmentByTag(tag)
        val page = existing ?: createSection(id)
        // Only a page that already had a view moves in (as before: a new page's add ran after the
        // motion was decided, and a page restored after the app was killed has no view yet).
        val moving = existing?.view
        // W5-MOTION: the shell around the page is decided BEFORE the transaction (in the order it always
        // ran, ahead of the page's own show callbacks), so no second relayout (the hero mode, the band)
        // lands inside the motion; the transaction then runs at once and the page is laid out and drawn
        // in its new place on the next frame.
        // The pill slides only for the user's own moves (a tab tapped already slid it; Back slides
        // it too); the app's own switches (a profile opening on Home, a tab that went away) place it.
        if (::tabBar.isInitialized) tabBar.setSelected(tabFor(id), animate = fromUser)
        // A new section always starts with the bar on screen.
        setTabBarShown(true)
        // The download pill: which page it rides over (it steps aside on a page that keeps no room
        // for it, DownloadPillRules.keepsRoom, and over Library's section / a hero page's first screen).
        if (::pill.isInitialized) pill.setPage(id)
        // Hero-first pages and pages that draw their own title (OwnHeaderPage: Live TV, the guide,
        // the categories) run edge to edge under the status bar; the strip is always there.
        val hero = isHeroPage(id)
        val ownHeader = hero || page is OwnHeaderPage
        if (::edge.isInitialized) edge.setHeroMode(ownHeader)
        // Search, and a page with its own header (no artwork under the status bar): drop Home's dark
        // over-art scrim (Home puts it back itself when shown again).
        if (::edge.isInitialized && (id == R.id.nav_search_results || (ownHeader && !hero))) edge.setOverArt(false)
        // P77: the protection fills in behind the strip only once a hero page's art has passed under
        // it, which the page itself reports (onArtBottom, after this). Every section starts with none.
        if (::strip.isInitialized && previous != id) strip.setHeroProgress(0f)
        // A page with its own title on the strip's line (onOwnTitle) wears its last report at once,
        // so the long resting fade never shows over its title for the frames before it reports again;
        // every other page has the full resting fade.
        val ownTitle = ownTitles[tag]
        if (::edge.isInitialized) edge.restFadeEndPx = ownTitle?.topPx ?: 0
        if (ownTitle != null && ::strip.isInitialized) strip.setHeroProgress(ownTitle.progress)
        // The sub pages (categories, the guide): the strip's back button is their back arrow.
        updateMenu()
        // At once (commitNow): the page is shown in this frame, not on a later loop while its motion
        // has already started on a GONE view.
        supportFragmentManager.commitNow {
            setReorderingAllowed(true)
            // Our own motion below is the only one: SESL's default push slid Home in over the
            // outgoing page (res/animator/page_none.xml) and could leave a page offset.
            setCustomAnimations(R.animator.page_none, R.animator.page_none, R.animator.page_none, R.animator.page_none)
            // isHidden, not isVisible: pages restored after the app was killed have no view yet and
            // aren't "visible", so they used to stay shown and overlap (e.g. search over Home).
            supportFragmentManager.fragments.forEach {
                if (it.tag?.startsWith("section_") == true && it.tag != tag && !it.isHidden) {
                    // A page hidden mid-settle never keeps a translationX (CLAUDE.md "Fragments").
                    it.view?.let(SectionMotion::cancel)
                    hide(it)
                }
            }
            if (existing != null) show(existing) else add(R.id.fragment_container, page, tag)
        }
        // A tab the user changed to (not a first show, a restore or a reselect): the page settles in
        // from the side its tab lies on (W4-MOTION), translation only (W5-MOTION). Every other switch
        // keeps the quick rise. Both start on the page's first drawn frame, and only if it is still the
        // page on screen then.
        val forward = orderOf(id) > orderOf(previous)
        val entering = page.view
        if (glided) {
            // It is there.
        } else if (slides && leaving != null && entering != null) {
            pages.slide(PageGlide.Page(leaving, riderOf(previous)), PageGlide.Page(entering, riderOf(id)), leavingX, forward) {
                thisSwitch == switchCount && page.isAdded && !page.isHidden && page.view === entering
            }
        } else if (rise && existing != null && moving != null) {
            val settle = fromUser
            pendingMotion = SectionMotion.whenDrawn(
                moving,
                still = { thisSwitch == switchCount && existing.isAdded && !existing.isHidden && existing.view === moving },
            ) { v ->
                pendingMotion = null
                if (settle) {
                    // A quick rise still fading this page (an app switch a moment ago) stops here: the
                    // settle is opaque on every frame (SectionMotion.enter puts the alpha back at 1).
                    v.animate().cancel()
                    SectionMotion.enter(v, forward)
                } else {
                    riseIn(v)
                }
            }
        }
        // Nothing slid after all: what rode on the page left goes with it.
        if (!pages.isSliding) pagesAtRest()
    }

    // ── Glide: the pages under a finger on the bar, and a tap's slide (PageGlide) ──

    /** Search's field floats over its page in a layer of its own: it moves with the page. */
    private fun riderOf(id: Int): View? =
        if (id == R.id.nav_search_results && ::searchPill.isInitialized) searchPill.view else null

    /** No page moves: a field that only rode on Search's page is out of sight with it. */
    private fun pagesAtRest() {
        if (::searchPill.isInitialized) searchPill.gone()
    }

    /** [barPages] is landing a glide: [select] switches without moving anything. */
    private var landing = false

    private val pages = PageGlide(object : PageGlide.Host {
        override fun pageOf(id: Int): View? {
            val tag = "section_$id"
            supportFragmentManager.findFragmentByTag(tag)?.view?.let { return it }
            if (supportFragmentManager.isStateSaved || supportFragmentManager.findFragmentByTag(tag) != null) return null
            // Not made yet (Search, or a glide before the tabs were preloaded): made as they are.
            val f = createSection(id)
            supportFragmentManager.commitNow {
                setReorderingAllowed(true)
                setCustomAnimations(R.animator.page_none, R.animator.page_none, R.animator.page_none, R.animator.page_none)
                add(R.id.fragment_container, f, tag)
                hide(f)
            }
            return f.view
        }

        override fun riderOf(id: Int): View? = this@MainActivity.riderOf(id)

        override fun onPeek(id: Int) {
            (supportFragmentManager.findFragmentByTag("section_$id") as? Section)?.onPeek()
            if (id == R.id.nav_search_results && ::searchPill.isInitialized) {
                hintSearch()
                searchPill.peek()
            }
        }

        override fun onRest() = pagesAtRest()
    })

    private val barPages = object : LumoraNavigationBar.Pager {
        private var tabs: List<Int> = emptyList()

        override fun begin(ids: List<Int>, at: Int): Boolean {
            if (supportFragmentManager.isStateSaved || isFinishing) return false
            // Whatever was still moving is in its place first.
            dropPendingMotion()
            pages.stop()
            supportFragmentManager.executePendingTransactions()
            supportFragmentManager.findFragmentByTag("section_$current")?.view?.let {
                it.animate().cancel()
                SectionMotion.cancel(it)
            }
            if (::fab.isInitialized) fab.close()
            if (::searchPill.isInitialized) searchPill.rest()
            tabs = ids
            // The tab it starts from is the page on screen: a sub page (the guide) stands for its tab.
            return pages.begin(ids.mapIndexed { i, id -> if (i == at) current else if (id == R.id.nav_search) R.id.nav_search_results else id }, at)
        }

        override fun moveTo(place: Float) = pages.moveTo(place)

        override fun land(id: Int) {
            // The page was changed under the finger (a profile opened, the app went away): that stands.
            if (!pages.isActive) return
            pages.rest(tabs.indexOf(id))
            if (tabFor(current) == id) return
            landing = true
            try {
                select(id)
            } finally {
                landing = false
            }
        }
    }

    /** The current switch (a settle waiting for its first frame checks it is still the latest). */
    private var switchCount = 0

    /** A settle / rise waiting for its page's first drawn frame. */
    private var pendingMotion: androidx.core.view.OneShotPreDrawListener? = null

    private fun dropPendingMotion() {
        pendingMotion?.removeListener()
        pendingMotion = null
    }

    /**
     * Where a section lies in the bar's order (Home, Live TV, Movies, Series, Library, Search), for
     * SectionMotion's side; a sub page (categories, the guide) lies just after its tab.
     */
    private fun orderOf(id: Int): Int {
        val tab = TAB_ORDER.indexOf(tabFor(id)).coerceAtLeast(0) * 2
        return if (tabFor(id) != id) tab + 1 else tab
    }

    /**
     * The app's own switches (not the user's tab taps, whose settle has no alpha at all): the new page
     * fades up from [SectionMotion.FROM_ALPHA] on the fast effects spring and is EXACTLY 1f after
     * [SectionMotion.ALPHA_MS] (W5-MOTION: its full-screen alpha layer lives a few frames; it was
     * 140 ms). Run on the page's first drawn frame. Animations off / power saver: simply there.
     */
    private fun riseIn(v: View) {
        v.animate().cancel()
        if (!SectionMotion.animates(v)) {
            v.alpha = 1f
            return
        }
        v.alpha = SectionMotion.FROM_ALPHA
        v.animate().alpha(1f).setStartDelay(0).setDuration(SectionMotion.ALPHA_MS)
            .setInterpolator(SectionMotion.EFFECTS)
            .withEndAction { v.alpha = 1f }.start()
    }

    override fun onResume() {
        super.onResume()
        // Back from Settings: whose colour the profile's picture takes may have changed.
        if (listsReady && activePlaylist.value != null) updateMenu()
        // Settings › Appearance › Profile button may have changed while Settings was up: no recreate.
        val bottom = ShellProfilePlacement.isBottom(settings.prefs)
        if (bottom != profileBottom) {
            profileBottom = bottom
            renderTop(topBar.value)
        }
        // Coming back from a player / details page: the tab bar is always reachable again.
        FloatingBarHider.of(binding.floatingTabBar).show()
        // A tab fade / page slide interrupted by leaving the screen must never leave it half there,
        // nor start late on the first frame after coming back.
        dropPendingMotion()
        supportFragmentManager.findFragmentByTag("section_$current")?.view?.let {
            it.animate().cancel()
            it.translationZ = 0f
            // SectionMotion's settle too: translation (and any alpha the rise left) back at rest.
            SectionMotion.cancel(it)
        }
    }

    private fun reselected() {
        (supportFragmentManager.findFragmentByTag("section_$current") as? Section)?.scrollToTop()
    }

    /** The tab bar slides away on settings pages and comes back on the tabs. */
    private fun setTabBarShown(shown: Boolean) {
        val bar = binding.floatingTabBar
        bar.animate().cancel()
        if (::fab.isInitialized) fab.setBarShown(shown)
        if (::pill.isInitialized) pill.setBarShown(shown)
        if (shown) {
            if (bar.visibility != View.VISIBLE) {
                bar.visibility = View.VISIBLE
                bar.alpha = 0f
                bar.animate().alpha(1f).setDuration(220).start()
            } else bar.alpha = 1f
            val hider = FloatingBarHider.of(bar)
            hider.show()
            // Anything that cancelled a slide (just above) and left the bar half off the screen:
            // bring it the rest of the way.
            if (!hider.hidden && bar.translationY != 0f) {
                bar.animate().translationY(0f).setDuration(220).setInterpolator(com.fahadali.lumora.ui.common.Motion.EMPHASIZED).start()
            }
        } else if (bar.visibility == View.VISIBLE) {
            bar.animate().alpha(0f).setDuration(160).withEndAction { bar.visibility = View.GONE; bar.alpha = 1f }.start()
        }
    }

    private fun createSection(id: Int): Fragment = when (id) {
        R.id.nav_live -> BrowseFragment.newInstance(Kind.LIVE)
        R.id.nav_movies -> HomeFragment.newInstance(Kind.MOVIE)
        R.id.nav_series -> HomeFragment.newInstance(Kind.SERIES)
        R.id.nav_movie_categories -> BrowseFragment.newInstance(Kind.MOVIE)
        R.id.nav_series_categories -> BrowseFragment.newInstance(Kind.SERIES)
        R.id.nav_library -> LibraryFragment()
        R.id.nav_guide -> TvGuideFragment()
        R.id.nav_search_results -> SearchFragment()
        else -> HomeFragment.newInstance(null)
    }

    fun openMultiView() {
        activePlaylist.value?.let { startActivity(MultiViewActivity.intent(this, it.id)) }
    }

    // ── Top strip / search ──

    /** A tap on one of the strip's actions (the old menu_shell items, same ids). */
    private fun onTopAction(id: Int) {
        when (id) {
            R.id.action_guide -> select(R.id.nav_guide)
            R.id.action_multiview -> openMultiView()
            R.id.action_link -> com.fahadali.lumora.ui.links.PlayLinks.show(this)
            R.id.action_categories -> openCategories()
            R.id.action_edit_rows -> (supportFragmentManager.findFragmentByTag("section_$current") as? com.fahadali.lumora.ui.home.HomeFragment)?.editRows()
            R.id.action_add -> dialogs.showAddChooser()
            R.id.action_search -> startSearch(typing = true)
            R.id.action_settings -> select(R.id.nav_settings)
            R.id.action_downloads -> startActivity(com.fahadali.lumora.ui.downloads.DownloadsActivity.intent(this))
            R.id.action_switch_source -> useSource(stremio = activePlaylist.value?.isStremio != true)
            R.id.action_profile -> showProfile()
        }
    }

    /**
     * "All categories" on Movies / Series. A Stremio profile opens Discover (its addons' catalogs by
     * genre and year, endless); IPTV keeps its category list (Browse).
     */
    private fun openCategories() {
        val series = current == R.id.nav_series
        val p = activePlaylist.value
        if (p == null || !p.isStremio) {
            select(if (series) R.id.nav_series_categories else R.id.nav_movie_categories)
            return
        }
        val type = if (series) com.fahadali.lumora.data.stremio.Stremio.TYPE_SERIES else com.fahadali.lumora.data.stremio.Stremio.TYPE_MOVIE
        val intent = com.fahadali.lumora.ui.browse.DiscoverActivity.intent(this, p.id, type)
        com.fahadali.lumora.ui.common.Navigator.start(this, intent)
    }

    /** Stremio: the profile button shows who's watching. */
    /** The profile button's picture and what it was made from: tab switches reuse it (they decoded the photo every time). */
    private var profileIconKey: Any? = null
    private var profileIconCache: ProfileIcon? = null

    /** The profile's picture and its own colour pair under it (null for a photo). */
    private class ProfileIcon(val drawable: android.graphics.drawable.Drawable?, val tint: Pair<Int, Int>?)

    private fun profileIcon(): ProfileIcon? {
        val p = activePlaylist.value ?: return null
        val look = if (p.isStremio) app.stremioProfiles.look(p.id, p.name) else null
        // It wears the page's light, whoever's it is, so the page's palette is part of its key.
        val scheme = com.fahadali.lumora.ui.lumen.LumenHost.of(this).palette.value
        val key = listOf(p.id, p.name, look, look?.photo?.let { java.io.File(it).lastModified() }, look?.let { profileLight(it.color) } ?: scheme)
        if (key == profileIconKey) return profileIconCache
        val drawable = buildProfileIcon(p, look)
        return ProfileIcon(drawable, profileTint(p, look)).also { profileIconKey = key; profileIconCache = it }
    }

    /**
     * What is painted under the picture: nothing under a Stremio profile's (it draws its whole self). An IPTV playlist's initial is not a colour the user picked, so it takes the
     * page's scheme ([letterTint]), never the profiles' indigo / violet by id.
     */
    private fun profileTint(p: PlaylistEntity, look: com.fahadali.lumora.data.stremio.StremioProfiles.Look?): Pair<Int, Int>? {
        if (look != null) return null
        val c = letterTint().first
        return c to c
    }

    /**
     * An initial's disc and ink: the page scheme's primaryContainer / onPrimaryContainer, made as
     * LumoraTheme makes them (seed from the LumenHost palette's art accent with Living art on, the
     * neutral seed otherwise; the dark container kept dark, its ink lifted to read on it).
     *
     * W5-MOTION: a title's scheme comes from LumoraSchemes' cache (the page's own theme has built it
     * already; same seed, style and container / ink rules, so the same pair); the neutral pair is the
     * neutral seed's own scheme as before (not the page's graphite), made once per process.
     */
    private fun letterTint(): Pair<Int, Int> {
        val palette = com.fahadali.lumora.ui.lumen.LumenHost.of(this).palette.value
        val key = com.fahadali.lumora.ui.m3e.LumoraSchemes.keyFor(palette, com.fahadali.lumora.ui.lumen.LumoraPrefs.livingArt(this))
        if (key.style == com.materialkolor.PaletteStyle.Neutral) return NEUTRAL_LETTER_TINT
        val cs = com.fahadali.lumora.ui.m3e.LumoraSchemes.scheme(key)
        val container = com.fahadali.lumora.ui.m3e.darkContainer(cs.primaryContainer)
        val ink = com.fahadali.lumora.ui.m3e.legibleOnContainer(container, cs.onPrimaryContainer)
        return container.toArgb() to ink.toArgb()
    }

    private fun buildProfileIcon(p: PlaylistEntity, look: com.fahadali.lumora.data.stremio.StremioProfiles.Look?): android.graphics.drawable.Drawable? {
        // Same box as the other toolbar icons (24dp) so it sits on their line, in the header and the chip.
        val size = (26 * resources.displayMetrics.density).toInt()
        if (look == null) {
            // IPTV: the playlist's initial, the same round button (fold animation, download ring) as a
            // Stremio profile's, in the page's scheme (primaryContainer / onPrimaryContainer).
            val letter = p.name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#"
            // tile = false: the strip / FAB paint the page's primaryContainer under it in their own
            // shape (ShellTopBar.profileTint = letterTint), so the cookie's corners are filled too.
            val (c, ink) = letterTint()
            return AvatarDrawable(0, c, size, letter = letter, tile = false, ink = ink).apply { setBounds(0, 0, size, size) }
        }
        // Read once: the picture is made again with every colour of the page.
        val photo = look.photo?.let { path ->
            val file = path + "|" + java.io.File(path).lastModified()
            profilePhoto?.takeIf { it.first == file }?.second
                ?: (android.graphics.BitmapFactory.decodeFile(path) ?: return null).also { profilePhoto = file to it }
        }
        return AvatarDrawable.of(look.copy(color = profileLight(ProfileLight.worn(look).color)), size, photo).apply { setBounds(0, 0, size, size) }
    }

    /** The profile's photo as last read, and which file it was. */
    private var profilePhoto: Pair<String, android.graphics.Bitmap>? = null

    /**
     * One light on a screen (2026-12-23, the owner: the picture "doesn't even match the rest of the glow"): on the pages the profile button
     * takes the page's colour, its shape and sign say whose it is; [own] where the page has none. On "Who's watching?" it is the other way
     * round: the page takes the profile's.
     */
    internal fun profileLight(own: Int): Int {
        if (!com.fahadali.lumora.ui.lumen.LumoraPrefs.livingArt(this) || !com.fahadali.lumora.ui.lumen.LumoraPrefs.profileFollows(this)) return own
        val p = com.fahadali.lumora.ui.lumen.LumenHost.of(this).palette.value
        // Muted art still lights its page (a grey-blue still, blue buttons); only a page with no colour at all leaves it its own.
        val o = com.fahadali.lumora.ui.lumen.Oklch
        return if (o.chroma(o.toLab(p.art.accent)) < 0.03f) own else p.art.accent
    }

    /** The profile button before there is a picture (the top bar shows its Material Symbol, Person). */
    private val contactIcon by lazy { androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_lumora_person) }

    /** True once [playlists] / [activePlaylist] exist (fragments restored early must not touch them). */
    override val listsReady: Boolean get() = ::playlists.isInitialized && ::activePlaylist.isInitialized

    private var rawPlaylists: StateFlow<List<PlaylistEntity>?>? = null
    override val playlistsOrNull: StateFlow<List<PlaylistEntity>?>? get() = rawPlaylists

    /** Profile look changed: refresh the chip's avatar. */
    fun refreshMenu() = updateMenu()

    /**
     * The strip's state from the section, the source, the profile's picture and the downloads
     * (ShellTopBarRules: the old menu's visibility rules, the user's order from ChipEditor).
     */
    private fun updateMenu() {
        if (!::playlists.isInitialized || !::activePlaylist.isInitialized) return
        val stremio = activePlaylist.value?.isStremio == true
        // Downloads on the strip while THIS profile's downloads need it (W6-DLVISIBLE: running,
        // queued, waiting or failed; finished-only follows Top bar buttons).
        val busy = ShellTopBarRules.downloadsBusy(downloadSummary)
        val ids = ShellTopBarRules.arranged(
            this,
            ShellTopBarRules.actionIds(current, stremio, isHeroPage(current), busy),
            busy,
        )
        val icon = if (ShellTopBarRules.showsProfile(current)) profileIcon() else null
        val profile = if (ShellTopBarRules.showsProfile(current)) icon?.drawable ?: contactIcon else null
        val bar = ShellTopBar(
            back = current in SUB_PAGES,
            actions = ids.map { ShellTopBarRules.action(this, it, stremio) },
            profileTitle = getString(R.string.profile),
            profile = profile,
            profileTint = icon?.tint?.takeIf { icon.drawable != null },
            download = downloadRing,
        )
        if (bar != topBar.value) topBar.update { bar } else renderTop(bar)
    }

    /**
     * The strip and the FAB from [bar] (W4-PROFILE): with the profile button at the top the strip
     * draws it all; at the bottom the strip keeps only the back button (and Search's field) and the
     * FAB menu has the actions and the profile.
     */
    private fun renderTop(bar: ShellTopBar) {
        if (!::strip.isInitialized || !::fab.isInitialized) return
        strip.render(ShellProfilePlacement.strip(bar, profileBottom))
        // LUMORA stands over the hero pages and stays while they scroll (the pages with a title of their own show that).
        val width = com.fahadali.lumora.ui.lumen.DeskMetrics.widthDp(this)
        strip.showMark(
            if (current in BAND_PAGES) current else 0,
            (com.fahadali.lumora.ui.cine.CineSizes.insetDp(width) * resources.displayMetrics.density).toInt(),
            if (width >= com.fahadali.lumora.ui.cine.CineSizes.UNFOLDED_MIN_DP) com.fahadali.lumora.ui.m3e.components.HeroShowcaseSizes.WIDE_HEADER_SCALE else 1f,
        )
        fab.render(bar, profileBottom, current, profileEntryLabel())
    }

    /** The FAB menu's profile entry: what the avatar opens (showProfile). */
    private fun profileEntryLabel(): String {
        val p = if (::activePlaylist.isInitialized) activePlaylist.value else null
        return getString(
            when {
                p?.isStremio == true -> R.string.w4p_fab_switch_profile
                ::playlists.isInitialized && playlists.value.none { !it.isStremio } -> R.string.add_playlist
                else -> R.string.w4p_fab_playlists
            },
        )
    }

    /** Where the profile flight lands: the strip's avatar, or the FAB with the button at the bottom. */
    private fun profileLanding(): android.graphics.Rect? =
        if (profileBottom) fab.profileBounds() else strip.profileBounds()

    /** Hides (true) or shows again (false: it settles in) the flight's landing spot. */
    private fun hideProfileLanding(hidden: Boolean) {
        if (profileBottom) fab.setFaceHidden(hidden) else strip.setButtonHidden(R.id.action_profile, hidden)
    }

    /**
     * Profile sheet from the top chip: every playlist (tap to switch), plus refresh / manage / account
     * details for the active one ([ProfileSwitchSheet], an M3E sheet that survives a fold and answers
     * in [onProfileSwitch]). Stremio opens "Who's watching?" instead; no IPTV playlist yet: Add.
     */
    private fun showProfile() {
        // Stremio has its own profiles; IPTV lists only IPTV playlists.
        if (activePlaylist.value?.isStremio == true) {
            profilePicker.show(ProfilePicker.Origin.CHIP)
            return
        }
        val list = playlists.value.filterNot { it.isStremio }
        val active = activePlaylist.value
        if (list.isEmpty() || active == null) {
            dialogs.showAddChooser()
            return
        }
        ProfileSwitchSheet.show(this)
    }

    /** What the playlist sheet answered ([ProfileSwitchSheet.KEY_RESULT]): today's actions, by the playlist's id. */
    private fun onProfileSwitch(b: Bundle) {
        val id = b.getLong(ProfileSwitchSheet.RESULT_PLAYLIST, -1L)
        when (b.getString(ProfileSwitchSheet.RESULT_ACTION)) {
            ProfileSwitchSheet.ACTION_SWITCH -> if (id >= 0) switchPlaylist(id)
            ProfileSwitchSheet.ACTION_REFRESH -> if (id >= 0) com.fahadali.lumora.work.RefreshScheduler.refreshNow(this, id)
            ProfileSwitchSheet.ACTION_MANAGE -> select(R.id.nav_playlists)
            ProfileSwitchSheet.ACTION_DEVICES -> com.fahadali.lumora.ui.settings.SettingsActivity.open(this, com.fahadali.lumora.ui.settings.SettingsActivity.Page.DEVICES)
            ProfileSwitchSheet.ACTION_ACCOUNT -> if (id >= 0) lifecycleScope.launch {
                val p = playlists.value.firstOrNull { it.id == id } ?: repo.getPlaylist(id) ?: return@launch
                dialogs.showAccount(p) { select(R.id.nav_playlists) }
            }
        }
    }

    private var sectionBeforeSearch = R.id.nav_home

    /** Which results tab search should open on: the kind of the page it was started from. */
    val searchKindHint: String get() = when (sectionBeforeSearch) {
        R.id.nav_movies, R.id.nav_movie_categories -> com.fahadali.lumora.data.db.Kind.MOVIE
        R.id.nav_series, R.id.nav_series_categories -> com.fahadali.lumora.data.db.Kind.SERIES
        else -> com.fahadali.lumora.data.db.Kind.LIVE
    }

    /** Run [query] in the open search (recent searches). */
    fun searchFor(query: String) {
        if (::searchPill.isInitialized) searchPill.setQuery(query)
    }

    /** The Search page with its field; [typing]: with the keyboard up (never for the tab's first tap). */
    private fun startSearch(typing: Boolean, fromUser: Boolean = true) {
        // Already open: back to typing (the field and keyboard) when that was asked for.
        if (searchPill.isOpen) {
            if (typing) searchPill.focus()
            return
        }
        if (current != R.id.nav_search_results) sectionBeforeSearch = current
        val from = strip.endWidth()
        select(R.id.nav_search_results, fromUser)
        // The Search page exists (and has told the field how far to lower) before the field opens,
        // so the very first open grows and lowers in one move (D-09: it lowered a frame or two late).
        if (!supportFragmentManager.isStateSaved) supportFragmentManager.executePendingTransactions()
        // Its page brings the field along (a slide, a glide); with no motion of its own, it grows out
        // of the strip's buttons.
        val carried = landing || pages.isSliding
        strip.setSuppressed(true, instant = carried)
        hintSearch()
        searchPill.open(from, typing, instant = carried)
    }

    private fun hintSearch() =
        searchPill.setHint(getString(if (activePlaylist.value?.isStremio == true) R.string.search_hint_titles else R.string.search_hint_short))

    /**
     * This profile's downloads changed (sampled, W6-DLVISIBLE): the pill; the strip's Downloads
     * button comes or goes with [ShellTopBarRules.downloadsBusy], else only its ring moves.
     */
    private fun onDownloadSummary(s: com.fahadali.lumora.data.download.DownloadSummary) {
        val before = downloadSummary
        downloadSummary = s
        if (::pill.isInitialized) pill.setSummary(s)
        if (ShellTopBarRules.downloadsBusy(before) != ShellTopBarRules.downloadsBusy(s)) updateMenu()
        else if (topBar.value.download != downloadRing) topBar.update { it.copy(download = downloadRing) }
    }

    /**
     * W6-DLFIX's DownloadNoticeHost: while this screen is started it says every failed download
     * itself ([onDownloadEvent]), so Downloads puts no second "Couldn't download" notice over it.
     * The hook can't tell whose download failed; the events can: the pill says this profile's when
     * it can, the notice everything else (another profile's: before, nothing at all was said here).
     */
    override fun showsDownloadNotices(): Boolean =
        ::pill.isInitialized && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /**
     * A download finished or failed (collected while started, as [showsDownloadNotices] says). A
     * failure: the pill's "Download failed" for one of this profile's while it can say it, else the
     * "Couldn't download X · View" notice Downloads puts on every other screen
     * ([DownloadPillRules.failureBy]). A finished one: nothing here ([DownloadPillRules.flashes]).
     * Internal for DownloadPillScreenTest (Downloads' events can't be sent from a test).
     */
    internal fun onDownloadEvent(e: com.fahadali.lumora.data.download.DownloadEvent) {
        if (!::pill.isInitialized || e !is com.fahadali.lumora.data.download.DownloadEvent.Failed) return
        // No profile known (0): every download is "this profile's" (Downloads.isFor).
        val mine = com.fahadali.lumora.data.download.Downloads.isFor(e.item, activePlaylist.value?.id ?: 0L)
        when (DownloadPillRules.failureBy(mine, pill.canAnnounce)) {
            DownloadPillRules.By.PILL -> pill.flash(e)
            DownloadPillRules.By.NOTICE -> {
                // Another screen in front (a translucent one, split screen): Downloads said it there.
                val front = app.frontActivity
                if (front != null && front !== this) return
                val item = e.item
                // The failure notice: the error glyph before its words, as the pill says one (Hud.Look).
                com.fahadali.lumora.ui.common.Hud.showFailure(
                    this,
                    getString(R.string.dlfix_couldnt_download, item.title),
                    getString(R.string.download_view),
                ) { openDownloads(item.id) }
            }
        }
    }

    /**
     * [section]'s own list of downloads is on screen or not (Library's Downloads section): the pill
     * steps aside while it is and that section is the one shown ([ShellDownloadPill.setPageShowsDownloads]).
     */
    fun setPageShowsDownloads(section: Int, shows: Boolean) {
        if (::pill.isInitialized) pill.setPageShowsDownloads(section, shows)
    }

    /**
     * [section] (Home, Movies, Series) shows its first screen at rest ([top]) or has scrolled on: the
     * download pill steps aside over that first screen while it is the section shown, and the
     * profile's ring says what runs instead ([ShellDownloadPill.setPageTop]).
     */
    fun setPageTop(section: Int, top: Boolean) {
        if (::pill.isInitialized) pill.setPageTop(section, top)
    }

    /** Downloads, at [itemId] when one was named (the pill's flash: the download that just failed). */
    private fun openDownloads(itemId: String?) {
        val intent = com.fahadali.lumora.ui.downloads.DownloadsActivity.intent(this)
        if (itemId != null) intent.putExtra(com.fahadali.lumora.data.download.EXTRA_ITEM_ID, itemId)
        startActivity(intent)
    }

    /** Implemented by sections that support "tap the tab again to scroll up". */
    interface Section {
        fun scrollToTop()

        /** Glide: the page, still hidden, is about to be seen beside the one on screen. */
        fun onPeek() {}
    }

    companion object {
        /** Sections opened from inside a tab: the strip's back button is their way back. */
        private val SUB_PAGES = setOf(R.id.nav_movie_categories, R.id.nav_series_categories, R.id.nav_guide)
        private const val KEY_ASK_SOURCE = "ask_source_at_start"
        /** Settings › Parental controls › Ask who's watching at start (Stremio). */
        const val KEY_ASK_PROFILE = "ask_profile_at_start"
        private const val KEY_LAST_IPTV = "last_iptv_playlist"
        private const val KEY_STREMIO_OFFERED = "stremio_signin_offered"
        /** A profile PIN asked before an addon link installs into it: this, then the link. */
        private const val PIN_FOR_LINK = "install_link:"

        /** A stremio:// link's "Install in…" (several profiles) and "Add addon?" (one): their answers. */
        private const val REQUEST_LINK_PROFILE = "lumora_link_profile"
        private const val REQUEST_LINK_CONFIRM = "lumora_link_confirm"
        private const val LINK_DIALOG_TAG = "lumora_link"

        /** In those dialogs' payload: the link, and the profiles' ids in the order offered. */
        private const val LINK_URL = "link"
        private const val LINK_PROFILES = "profiles"
        private const val LINK_NAMES = "profile_names"

        /** Set once a profile has been offered Stremio sign-in (or chose to go without). */
        fun stremioOfferedKey(profileId: Long) = "${KEY_STREMIO_OFFERED}_$profileId"

        private const val STATE_SECTION = "section"
        private const val STATE_CHOOSER = "chooser_up"
        private const val STATE_PICKER = "picker_up"
        private const val STATE_PICKER_FROM = "picker_from"
        private const val STATE_SEARCH = "search_open"
        private const val STATE_QUERY = "search_query"
        private const val STATE_TYPING = "search_typing"
        private const val STATE_BEFORE_SEARCH = "section_before_search"
        /** The desk's stage fragment's tag (W2-SHELL drops one restored from an older version). */
        private const val OLD_STAGE_TAG = "stage"
        private const val EXTRA_USE_SOURCE = "use_source"
        private const val EXTRA_GO_HOME = "go_home"

        /** Back to the main screen's Home, closing any Settings pages on top. */
        fun homeIntent(context: android.content.Context) = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_GO_HOME, true)

        /** Switch to IPTV / Stremio from a Settings page. */
        fun useSourceIntent(context: android.content.Context, stremio: Boolean) = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_USE_SOURCE, stremio)

        private const val EXTRA_RELOCK = "relock"

        /**
         * Back to the main screen with "Who's watching?" and the PIN up, closing whatever is on top
         * (the Player, a title page, Settings): LumoraApp's "Ask for the PIN again" (P40).
         */
        fun relockIntent(context: android.content.Context) = Intent(context, MainActivity::class.java)
            // NO_USER_ACTION: not the user leaving the page, so the player doesn't shrink into
            // picture-in-picture (onUserLeaveHint / auto-enter) on its way out.
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            .putExtra(EXTRA_RELOCK, true)

        /** The page entrance when it isn't Home (docs 6): a 16dp rise over 240ms, then a settle step. */
        private const val ENTRANCE_RISE_DP = 16f
        private const val ENTRANCE_MS = 240L
        private const val SETTLE_AFTER_MS = 80L

        /** P77: the band comes in over this much scroll once the art has passed under the chips. */
        private const val BAND_RAMP_DP = 24f

        /** The hero pages that get the band past their art (Search never does). */
        private val BAND_PAGES = setOf(R.id.nav_home, R.id.nav_movies, R.id.nav_series)
        private const val SPLASH_MAX_MS = 12_000L
        private const val WARMUP_MIN_MS = 250L
        private const val WARMUP_MAX_MS = 9_000L
        /** The page of a playlist switched to; past this it says itself that it loads. */
        private const val SWITCH_MAX_MS = 45_000L
        /** The process's, not the screen's: a fold makes the screen again. */
        private var startedOnLast = false
        private const val SWITCH_WORDS_MS = 1_500L
        private const val REBUILD_AFTER_MS = 30 * 60 * 1000L
        private const val SPINNER_DELAY_MS = 300L
        private val TABS = setOf(R.id.nav_home, R.id.nav_live, R.id.nav_movies, R.id.nav_series, R.id.nav_library)

        /** The bar's order (SectionMotion: a tab further along comes in from the end). */
        private val TAB_ORDER = listOf(R.id.nav_home, R.id.nav_live, R.id.nav_movies, R.id.nav_series, R.id.nav_library, R.id.nav_search)
    }
}
