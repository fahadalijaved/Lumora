package com.fahadali.lumora.ui.details

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.AirDates
import com.fahadali.lumora.data.EpisodeOrder
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.download.DownloadText
import com.fahadali.lumora.data.download.EXTRA_ITEM_ID
import com.fahadali.lumora.data.download.EnqueueResult
import com.fahadali.lumora.data.stremio.CinemetaMatch
import com.fahadali.lumora.data.stremio.EpisodeFeed
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.data.stremio.FeedEpisode
import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.People
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.data.xtream.Episode
import com.fahadali.lumora.data.xtream.SeriesInfo
import com.fahadali.lumora.data.xtream.XtreamClient
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.common.ensureNotificationPermission
import com.fahadali.lumora.ui.common.followWatchedTicks
import com.fahadali.lumora.ui.common.ratingLabel
import com.fahadali.lumora.ui.downloads.DownloadPlayback
import com.fahadali.lumora.ui.downloads.DownloadsActivity
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.BreathingField
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LumoraSoftArt
import com.fahadali.lumora.ui.stremio.ResumeChoice
import com.fahadali.lumora.work.EpisodeReminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt
import com.fahadali.lumora.data.stremio.TitleArt as StremioArt

/**
 * A film's or a series' page (Stremio or IPTV), Material 3 Expressive in Compose
 * (docs/M3E_MIGRATION.md 4; [DetailsScreen] draws it from [DetailsUi]). The art first: the
 * backdrop edge to edge with the logo, the meta line and the IMDb mark on it; Play (or Resume
 * S1 E16) as the large filled button with where you are under it; the quick actions as one
 * connected button group; the notifications switch; the synopsis; then the sections as tabs
 * pinned under the collapsing top bar: Episodes (seasons as a scrolling chip row, the episodes as
 * cards in a lazy list), More like this (a poster grid) and Details & cast.
 *
 * The breathing field (Living art) is this activity's background View, under the ComposeView,
 * whose page draws no background of its own. This class keeps every rule of the page: the art (first
 * good art wins), the logo hold, the meta from the tap's warm-up (saved copy, then the refresh),
 * Play / Resume per profile, ticks, downloads, reminders and the episode feed, a fold handled in
 * place, and the saved state. Info comes live (Xtream) or from the profile's addons.
 */
class DetailsActivity : AppCompatActivity(), DetailsHost {

    private val ui = DetailsUi()
    private val repo by lazy { app.repository }
    private val channelId by lazy { intent.getLongExtra(EXTRA_CHANNEL_ID, -1) }

    private lateinit var fieldHost: FieldHost
    private lateinit var field: BreathingField
    private lateinit var composeView: ComposeView

    private lateinit var channel: ChannelEntity
    /** Xtream titles; null for Stremio ones (their info comes from the user's addons). */
    private var client: XtreamClient? = null
    /** Stremio title: (type, id), and each episode's Stremio video id (by our synthetic Episode.id). */
    private var stremio: Pair<String, String>? = null
    private var stremioVideoIds: Map<Long, String> = emptyMap()
    private var series: SeriesInfo? = null
    private var seasonNumbers: List<Int> = emptyList()
    private var selectedSeason = 0
    /** The season has been decided (restored, or jumped to the Play target once). */
    private var seasonChosen = false
    private var progress: Map<String, WatchProgressEntity> = emptyMap()
    private var favorite = false

    /** Logo candidates, best first, gathered as they become known (MetaHub on open, the addon's with the meta). */
    private val logoCandidates = LinkedHashSet<String>()
    private val logoTried = HashSet<String>()
    private var logoShown: String? = null
    private var logoJob: Job? = null
    /** The text title has been on screen long enough that a logo now would be seen as a jump. */
    private var titleSettled = false
    private var textShownAt = 0L
    private val openedAt = android.os.SystemClock.uptimeMillis()
    /** The meta is still on its way: it may yet bring a logo candidate. */
    private var metaPending = false
    private var titleWait: Job? = null

    private var stremioMeta: Meta? = null
    private var section: DetailsSection? = null
    private var sections: List<DetailsSection> = emptyList()
    private val onEpisodes get() = section == DetailsSection.EPISODES && sections.isNotEmpty()

    private var playerSubtitle = ""
    private var metaGenres: List<String> = emptyList()

    /** The quick actions wait a moment for the info (it brings the trailer), then show (P22). */
    private var actionsWait: Job? = null
    private var actionSlotsFixed = false
    private var progressLoaded = false
    private var moreFromAsked = false

    private var wantSeason: Int? = null
    private var feedNew: Set<String> = emptySet()
    private var feed: EpisodeFeed? = null

    private var iptvImdb: String? = null
    private var iptvMeta: Meta? = null
    private var iptvLookup: Job? = null

    // ── Lumora ──
    private lateinit var lumen: LumenHost
    private var lumenOn = false
    private var paletteKey: String? = null
    private var paletteTaken = false
    private var paletteAsking = false
    private var titlePalette: ArtPalette? = null
    private var fieldArtTaken = false
    private var fieldBackdrop: String? = null
    private var fieldPoster: String? = null
    private var fieldFadeUntil = 0L
    private var posterLoaded = false
    private var artWait: Job? = null
    private var firstFrameDrawn = false
    /** Restored after process death: where the list was (index, offset), applied once. */
    private var restoreScroll: Pair<Int, Int>? = null
    private var savedWindowBackground: android.graphics.drawable.Drawable? = null

    /** The artwork the header shows or loads; a real landscape backdrop is up ([hasBackdrop]). */
    private var artShown: String? = null
    private var hasBackdrop = false
    private var trailerId: String? = null

    /** What Play does once the page knows (null: it says what it waits for). */
    private var playAction: (() -> Unit)? = null
    private var playTarget: Episode? = null
    private var movieButtonsShown = false
    private var whereDecided = false
    private var movieDownload: DownloadItem? = null
    private var episodeDownloads: Map<String, DownloadItem> = emptyMap()
    private var relatedStarted = false
    private var relatedLoader: (suspend (Boolean) -> List<RelatedSection.Pick>?)? = null
    private var relatedJob: Job? = null
    private var relatedStars: Job? = null
    private var moreFromFollow: Job? = null
    private var trailerTitlesJob: Job? = null

    private fun perf(message: String) =
        PerfLog.log("details +${android.os.SystemClock.uptimeMillis() - openedAt}ms $message")

    private val night: Boolean
        get() = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge to edge, transparent bars; the status bar's icons follow the page (DetailsScreen).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // W4-MOTION: going back, the page sinks away on the expressive spring (it grew out of the card).
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.lumora_page_return, R.anim.lumora_page_close)
        }
        lumen = LumenHost.of(this)
        lumen.restore(savedInstanceState)
        PaletteStore.preload(this)
        CinemetaMatch.preload(app)
        perf("open")

        // The breathing field behind, the page over it.
        field = BreathingField(this)
        fieldHost = FieldHost(this).apply { addView(field) }
        composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                // Living art turned over in Settings: the theme reads it again.
                key(ui.livingArt) { LumoraTheme { DetailsScreen(ui, this@DetailsActivity) } }
            }
        }
        val root = FrameLayout(this)
        root.addView(fieldHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(composeView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        root.viewTreeObserver.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener {
            private var done = false
            override fun onDraw() {
                if (done) return
                done = true
                firstFrameDrawn = true
                perf("first frame")
                root.post { root.viewTreeObserver.removeOnDrawListener(this) }
            }
        })

        selectedSeason = savedInstanceState?.getInt(STATE_SEASON) ?: 0
        seasonChosen = savedInstanceState?.containsKey(STATE_SEASON) == true
        section = savedInstanceState?.getString(STATE_SECTION)?.let { s -> DetailsSection.entries.firstOrNull { it.name == s } }
        if (savedInstanceState == null) {
            wantSeason = DetailsHandoff.seasonOrNull(intent.getIntExtra(EXTRA_SEASON, -1))
            if (wantSeason != null) seasonChosen = true
        } else {
            ui.entered = true
            val i = savedInstanceState.getInt(STATE_LIST_INDEX, -1)
            if (i >= 0) restoreScroll = i to savedInstanceState.getInt(STATE_LIST_OFFSET, 0)
            ui.plotExpanded = savedInstanceState.getBoolean(STATE_PLOT, false)
        }
        savedInstanceState?.getStringArrayList(STATE_EXPANDED)?.forEach { k ->
            val (s, n) = k.split(':').mapNotNull(String::toIntOrNull).takeIf { it.size == 2 } ?: return@forEach
            ui.expandedPlots[s to n] = true
        }
        readSpoilerSetting()
        ui.playLabel = getString(R.string.play)

        applyLivingArt()
        intent.getStringExtra(EXTRA_URL)?.takeIf { Stremio.parseKey(it) != null }?.let { startPalette(it) }

        lifecycleScope.launch {
            val ch = repo.findChannel(
                channelId,
                intent.getLongExtra(EXTRA_PLAYLIST_ID, -1).takeIf { it >= 0 },
                intent.getStringExtra(EXTRA_URL),
                intent.getStringExtra(EXTRA_SERIES_NAME),
            ) ?: transientStremio()
            val playlist = ch?.let { repo.getPlaylist(it.playlistId) }
            val c = playlist?.let { repo.xtreamClient(it) }
            stremio = ch?.url?.let { Stremio.parseKey(it) }
            perf("channel row read")
            metaPending = stremio != null
            if (ch == null || (stremio == null && (c == null || ch.streamId == null))) {
                // Never just vanish back to the previous page: say why, on that page once it is back
                // (this one is closing; a Toast only when there is no page left at all).
                Hud.later(this@DetailsActivity, R.string.details_unavailable, long = true)
                finish()
                return@launch
            }
            channel = ch
            client = c
            startPalette(ch.url)
            ui.title = Titles.clean(ch.name)
            ui.series = ch.kind == Kind.SERIES
            ui.filmTitle = Titles.clean(ch.name)
            showLogo(listOfNotNull(StremioArt.logo(ch.url)), holdText = true)
            if (stremio == null) openIptvMatch(ch)
            setMeta(null, null)
            setRatingChips(null, ch.rating)
            reserveWhere(ch)
            loadPoster(ch.logo)
            showBackdrop(StremioArt.backdrop(ch.url))
            launch {
                favorite = repo.isFavorite(ch.playlistId, ch.url)
                ui.favorite = favorite
                if (favorite && ui.actionsShown) updateNotifyRow(reveal = true)
            }
            ui.peopleTappable = stremio != null && try {
                app.stremioFor(ch.playlistId).canSearch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (ch.kind == Kind.SERIES) {
                followEpisodeDownloads()
                followEpisodeFeed()
                followReminders()
            }
            followWatchedTicks(app.watchedStores) { ui.ticksVersion++ }
            load()
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    watched.keys.collect { keys ->
                        ui.watchedKeys = keys
                        updateSeasonTicks()
                        updateWatchedAction()
                        val s = series
                        if (s != null && progressLoaded) updateSeriesButton(s.episodes.values.flatten()) else updateCallout()
                    }
                }
                repo.observeProgressChanges().collect { refreshProgress() }
            }
        }
    }

    /** A Stremio title that isn't in any imported catalog (an addon search result): built from the extras. */
    private fun transientStremio(): ChannelEntity? {
        val url = intent.getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("stremio:") } ?: return null
        val (type, _) = Stremio.parseKey(url) ?: return null
        return ChannelEntity(
            id = -1, playlistId = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1), position = 0,
            name = intent.getStringExtra(EXTRA_NAME).orEmpty(), groupTitle = "",
            logo = intent.getStringExtra(EXTRA_POSTER), url = url,
            kind = if (type == Stremio.TYPE_SERIES) Kind.SERIES else Kind.MOVIE,
        )
    }

    /** This title's profile's ticks (each Stremio profile keeps its own). */
    private val watched get() = app.watchedFor(channel.playlistId)

    private fun snack(text: CharSequence, action: String? = null, long: Boolean = false, onAction: (() -> Unit)? = null) =
        ui.snack(lifecycleScope, text.toString(), action, long, onAction)

    private fun snack(res: Int, long: Boolean = false) = snack(getString(res), long = long)

    // ── Lifecycle ──

    override fun onStart() {
        super.onStart()
        if (::lumen.isInitialized && LumoraPrefs.livingArt(this) != lumenOn) applyLivingArt()
    }

    override fun onResume() {
        super.onResume()
        // Back from Settings with spoilers hidden / shown: the rows follow.
        readSpoilerSetting()
        // Back from the player: a season download's last word, held while the video played.
        heldSeasonNotice?.let { heldSeasonNotice = null; sayHere(it) }
        // A source chosen meanwhile, or the setting.
        followPickable()
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (lumenOn && ev.actionMasked == android.view.MotionEvent.ACTION_DOWN && ::field.isInitialized) field.touched()
        return super.dispatchTouchEvent(ev)
    }

    /**
     * Folded or unfolded in place: Compose lays the page out for the new screen; the rest stays
     * (the desk and its hand-over are gone for good: a title page is always a full page).
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // A fold mid-fade lands on the end state (F.6).
        if (lumen.frame().t < 1f) {
            val p = lumen.palette.value
            lumen.show(ArtPalette(p.key, p.art, p.pageDark, p.pageLight, p.source, p.neutral), this, animate = false)
        }
        if (lumenOn && android.os.SystemClock.uptimeMillis() < fieldFadeUntil) {
            fieldFadeUntil = 0L
            titlePalette = titlePalette?.let { ArtPalette(it.key, it.art, it.pageDark, it.pageLight, it.source, it.neutral) }
            fieldHost.post { showField(animate = false) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_EXPANDED, ArrayList(ui.expandedPlots.keys.map { "${it.first}:${it.second}" }))
        outState.putInt(STATE_SEASON, selectedSeason)
        section?.let { outState.putString(STATE_SECTION, it.name) }
        outState.putInt(STATE_LIST_INDEX, ui.list.firstVisibleItemIndex)
        outState.putInt(STATE_LIST_OFFSET, ui.list.firstVisibleItemScrollOffset)
        outState.putBoolean(STATE_PLOT, ui.plotExpanded)
        if (::lumen.isInitialized) lumen.save(outState)
    }

    // ── Lumora: the title paints the page ──

    /**
     * Living art on: the breathing field behind the page, the window's own background null (one
     * layer under the page). Off: the window's background and the theme's surface.
     */
    private fun applyLivingArt() {
        val on = LumoraPrefs.livingArt(this)
        lumenOn = on
        ui.livingArt = on
        fieldHost.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            if (savedWindowBackground == null) savedWindowBackground = window.decorView.background
            window.setBackgroundDrawable(null)
            showField(animate = false)
        } else {
            savedWindowBackground?.let { window.setBackgroundDrawable(it) }
            savedWindowBackground = null
        }
    }

    private fun startPalette(url: String) {
        val key = PaletteStore.keyFor(url)
        if (key == paletteKey) return
        paletteKey = key
        if (paletteTaken) return
        PaletteStore.cached(key)?.let { takePalette(it, animate = firstFrameDrawn) }
    }

    /** The title's palette, once per visit (first good art wins). */
    private fun takePalette(p: ArtPalette, animate: Boolean) {
        if (paletteTaken) return
        paletteTaken = true
        titlePalette = p
        lumen.show(p, this, animate)
        showField(animate)
    }

    private fun showField(animate: Boolean) {
        if (!lumenOn) return
        field.show(titlePalette, fieldBackdrop, fieldPoster, animate)
        if (animate) fieldFadeUntil = android.os.SystemClock.uptimeMillis() + LumenHost.FADE_MS
    }

    /** A picture is in Coil's cache: the real [backdrop] at once, the poster after a short wait for it. */
    private fun artArrived(backdrop: String?) {
        if (backdrop != null) {
            artWait?.cancel()
            artWait = null
            takeArt()
        } else if (artWait == null && (!paletteTaken || !fieldArtTaken)) {
            artWait = lifecycleScope.launch {
                delay(POSTER_ART_WAIT_MS)
                artWait = null
                takeArt()
            }
        }
    }

    private fun takeArt() {
        if (!::channel.isInitialized) return
        val bd = artShown?.takeIf { hasBackdrop }
        val poster = channel.logo?.trim()?.takeIf { posterLoaded && it.isNotEmpty() }
        if (bd == null && poster == null) return
        if (!fieldArtTaken) {
            fieldArtTaken = true
            fieldBackdrop = bd
            fieldPoster = poster
            if (paletteTaken) showField(animate = true)
        }
        if (paletteTaken || paletteAsking) return
        val key = paletteKey ?: return
        paletteAsking = true
        lifecycleScope.launch {
            val p = try {
                PaletteStore.of(this@DetailsActivity, key, bd, poster)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "palette for $key failed", e)
                null
            }
            paletteAsking = false
            if (key != paletteKey || paletteTaken) return@launch
            if (p != null) takePalette(p, animate = true) else showField(animate = true)
        }
    }

    // ── The art ──

    /**
     * The poster, decoded tiny and made soft once (LumoraSoftArt: no blur pass, every API level):
     * a wash under the sharp poster or backdrop. Its file lands in Coil's disk cache on the
     * way, which is what the palette and the field read.
     */
    private fun loadPoster(url: String?) {
        val u = url?.trim()?.takeIf { it.isNotEmpty() } ?: return
        lifecycleScope.launch {
            val soft = LumoraSoftArt.load(this@DetailsActivity, u, LumoraSoftArt.POSTER_W, LumoraSoftArt.POSTER_H) ?: return@launch
            perf("poster wash shown (soft ${soft.width}x${soft.height})")
            posterLoaded = true
            ui.poster = soft
            artArrived(backdrop = null)
            delay(500)
            if (!hasBackdrop) {
                val width = (resources.displayMetrics.widthPixels / 2).coerceIn(1, 720)
                val cover = fetch(u, width, width * 3 / 2)
                if (!hasBackdrop) ui.posterCover = cover?.first?.asImageBitmap()
            }
        }
    }

    /**
     * The hero's artwork: a real backdrop only (a poster is the blurred wash), and first good art
     * wins: a later url for the same title (the meta's own) never swaps the header under the user.
     */
    private fun showBackdrop(backdrop: String?) {
        if (hasBackdrop) return
        val art = backdrop?.takeIf { it.isNotBlank() } ?: return
        if (art == artShown) return
        artShown = art
        perf("wall asked: backdrop")
        val w = resources.displayMetrics.widthPixels.coerceAtMost(BACKDROP_MAX_PX)
        lifecycleScope.launch {
            val r = fetch(art, w, w * 4 / 5)
            if (r == null) {
                // No backdrop after all: the wash stays; a later url can still win.
                if (artShown == art) artShown = null
                return@launch
            }
            if (artShown != art || hasBackdrop) return@launch
            hasBackdrop = true
            ui.backdrop = r.first.asImageBitmap()
            ui.posterCover = null
            perf("wall shown: backdrop (${r.second})")
            artArrived(backdrop = art)
        }
    }

    /** A picture through the app's image loader (its own pool for MetaHub), or null. */
    private suspend fun fetch(url: String, w: Int, h: Int): Pair<Bitmap, String>? = try {
        val req = ImageRequest.Builder(this).data(url)
            .size(w.coerceAtLeast(1), h.coerceAtLeast(1))
            .scale(coil3.size.Scale.FILL)
            .precision(Precision.INEXACT)
            .build()
        (imageLoader.execute(req) as? SuccessResult)?.let { it.image.toBitmap() to it.dataSource.name }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    // ── The logo ──

    /**
     * The title's logo in place of the text title: the first of [urls] that loads wins. [holdText]
     * (opening): the text title is held (its place kept) for up to [TEXT_WAIT_MS] while the logo
     * comes, so the page doesn't show the text and then swap it. Once a logo is chosen it stays.
     */
    private fun showLogo(urls: List<String>, holdText: Boolean = false) {
        if (logoShown != null || titleSettled) return
        val fresh = urls.filter { logoCandidates.add(it) }
        if (fresh.isEmpty()) return
        fresh.firstNotNullOfOrNull { u -> ArtPrefetch.memoryBitmap(this, u)?.let { u to it } }?.let { (u, bmp) ->
            perf("logo from memory, first frame")
            logoTried += u
            applyLogo(u, bmp)
            return
        }
        if (holdText && titleWait == null && ui.titleMode == TitleMode.HELD) {
            titleWait = lifecycleScope.launch {
                delay(TEXT_WAIT_MS)
                perf("no logo yet: text title")
                showTextTitle()
            }
        }
        if (logoJob?.isActive == true) return
        logoJob = lifecycleScope.launch {
            while (logoShown == null && !titleSettled) {
                val url = logoCandidates.firstOrNull { it !in logoTried } ?: break
                logoTried += url
                perf("asking for $url")
                val bmp = ArtPrefetch.awaitLogo(this@DetailsActivity, url) ?: continue
                applyLogo(url, bmp)
                return@launch
            }
            if (logoShown == null && !metaPending) showTextTitle()
        }
    }

    /** The logo up, unless the text title has been showing a while (then it stays this visit). */
    private fun applyLogo(url: String, bmp: Bitmap) {
        val sinceText = if (textShownAt == 0L) 0L else android.os.SystemClock.uptimeMillis() - textShownAt
        if (sinceText > LATE_SWAP_MS) {
            titleSettled = true
            perf("logo arrived ${sinceText}ms after the text: keeping the text")
            return
        }
        logoShown = url
        val lum = logoLuminance(bmp)
        ui.logoHalo = when {
            lum == null || contrast(lum, SCRIM_LUMINANCE) >= HALO_CONTRAST -> null
            lum < 0.4 -> 0xB3FFFFFF.toInt()
            else -> 0xB3000000.toInt()
        }
        titleWait?.cancel(); titleWait = null
        ui.logo = bmp.asImageBitmap()
        ui.titleMode = TitleMode.LOGO
        perf("logo shown")
    }

    private fun showTextTitle() {
        titleWait?.cancel(); titleWait = null
        if (ui.titleMode == TitleMode.LOGO) return
        if (textShownAt == 0L) textShownAt = android.os.SystemClock.uptimeMillis()
        ui.titleMode = TitleMode.TEXT
    }

    private fun contrast(a: Double, b: Double) = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)

    /** Average luminance of a logo's solid pixels (null: nothing solid to judge, or unreadable). */
    private fun logoLuminance(b: Bitmap): Double? = runCatching {
        var sum = 0.0
        var weight = 0.0
        val sx = maxOf(1, b.width / 64)
        val sy = maxOf(1, b.height / 32)
        for (y in 0 until b.height step sy) for (x in 0 until b.width step sx) {
            val c = b.getPixel(x, y)
            val a = android.graphics.Color.alpha(c) / 255.0
            if (a < 0.25) continue
            sum += ColorUtils.calculateLuminance(c or 0xFF000000.toInt()) * a
            weight += a
        }
        if (weight == 0.0) null else sum / weight
    }.getOrNull()

    // ── Loading the info ──

    private suspend fun load() {
        ui.loading = true
        ui.error = null
        perf("info asked")
        actionsWait?.cancel()
        actionsWait = if (ui.actionsShown) null else lifecycleScope.launch {
            delay(TEXT_WAIT_MS)
            showActions(null)
        }
        // A film plays from its id alone: its Play needn't wait for the info.
        if (channel.kind == Kind.MOVIE) showMovieButtons()
        var failed = false
        try {
            when {
                stremio != null -> loadStremio()
                channel.kind == Kind.SERIES -> loadSeries()
                else -> loadMovie()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Lumora", "details load failed", e)
            failed = true
            showLoadError(
                when (e) {
                    is java.net.UnknownHostException, is java.net.ConnectException,
                    is java.net.SocketTimeoutException -> R.string.details_no_connection
                    else -> R.string.details_provider_silent
                }
            )
            if (channel.kind == Kind.MOVIE) showMovieButtons()
            relatedPageFailed()
        } finally {
            ui.loading = false
            buildSections()
            actionsWait?.cancel()
            actionsWait = null
            showActions(if (failed) null else trailerId)
            updateNotifyRow(reveal = true)
            perf("info shown")
            maybeApplyScroll()
            // More like this once the page's own info is drawn (never on that frame).
            if (!failed) composeView.post { startRelated() }
        }
    }

    private fun showLoadError(message: Int) {
        ui.error = ErrorNote(getString(message), retry = true, episodesOnly = false)
    }

    private fun showEpisodesNote(message: Int) {
        ui.error = ErrorNote(getString(message), retry = false, episodesOnly = true)
    }

    override fun onRetry() {
        if (!::channel.isInitialized) return
        lifecycleScope.launch { load() }
    }

    /** Stremio: meta from the first addon that has it (a copy from disk answers at once), episodes from its videos. */
    private suspend fun loadStremio() {
        val (type, id) = stremio!!
        val addons = app.stremioFor(channel.playlistId)
        val meta = addons.meta(type, id, saved = true)
        perf("meta arrived${if (meta == null) " (none)" else ""}")
        metaPending = false
        if (meta == null) {
            val anyone = addons.addons.value.any { it.supports("meta", type, id) }
            showLoadError(if (anyone) R.string.details_addons_unreachable else R.string.details_no_addon)
            if (channel.kind != Kind.SERIES) showMovieButtons()
            relatedPageFailed()
            return
        }
        stremioMeta = meta
        val m = meta.preview
        trailerId = meta.trailer
        showBackdrop(m.background ?: meta.imdbId?.let(StremioArt::metahubBackdrop))
        showLogo(listOfNotNull(
            StremioArt.logo(channel.url, m.logo),
            StremioArt.logo(channel.url),
            meta.imdbId?.let(StremioArt::metahubLogo),
        ).distinct())
        if (logoShown == null && logoJob?.isActive != true) showTextTitle()
        setRatingChips(meta.certification, m.imdbRating ?: channel.rating)
        metaGenres = EpisodeRows.pillGenres(m.genres, TitleFacts.LINE_GENRES)
        showCast(meta.castMembers, meta.cast)
        showCrew(meta.director)
        bindTrailers(meta.trailers)
        showGenreChips(m.genres, type)
        showFacts(TitleFacts.forMeta(meta, series = channel.kind == Kind.SERIES, locale = appLocale()))
        setPlot(m.description)
        if (channel.kind == Kind.SERIES && meta.videos.isEmpty()) {
            setMeta(m.releaseInfo, null)
            updateCallout()
            showEpisodesNote(R.string.details_no_episodes)
            followRefresh(type, id, meta)
            return
        }
        if (channel.kind != Kind.SERIES) {
            setMeta(m.releaseInfo, meta.runtime)
            updateCallout()
            showMovieButtons()
            followRefresh(type, id, meta)
            return
        }
        showStremioEpisodes(meta)
        followRefresh(type, id, meta)
    }

    /** A meta kept from an earlier run shows at once and is refreshed behind it: newer episodes come in. */
    private fun followRefresh(type: String, id: String, shown: Meta) {
        lifecycleScope.launch {
            val fresh = app.stremioFor(channel.playlistId).refreshedMeta(type, id, shown) ?: return@launch
            if (fresh.trailers != shown.trailers) {
                bindTrailers(fresh.trailers)
                refreshSections()
            }
            if (channel.kind != Kind.SERIES) {
                stremioMeta = fresh
                return@launch
            }
            if (fresh.videos.isEmpty() || fresh.videos == shown.videos) return@launch
            perf("episodes refreshed: ${shown.videos.size} -> ${fresh.videos.size}")
            stremioMeta = fresh
            if (ui.error?.episodesOnly == true) ui.error = null
            showStremioEpisodes(fresh)
        }
    }

    /** A series' seasons and episodes from its meta. */
    private suspend fun showStremioEpisodes(meta: Meta) {
        val m = meta.preview
        val ids = HashMap<Long, String>()
        val bySeason = meta.videos.sortedWith(compareBy({ it.season == 0 }, { it.season }, { it.episode }))
            .mapIndexed { i, v ->
                ids[i.toLong()] = v.id
                Episode(
                    id = i.toLong(), season = v.season, number = v.episode,
                    title = v.title.ifBlank { getString(R.string.episode_number, v.episode) },
                    containerExt = "", image = v.thumbnail, plot = v.overview,
                    durationSecs = EpisodeRows.runtimeSecs(v.runtime, meta.runtime, v.season),
                    airDate = AirDates.parse(v.released),
                )
            }.groupBy { it.season }
        stremioVideoIds = ids
        ui.ratings = EpisodeRatings.of(meta.videos)
        ratingsImdb = (meta.imdbId ?: m.id).takeIf { it.startsWith("tt") }
        ui.ratingsShown = ui.ratings.isNotEmpty() || ratingsImdb != null
        series = SeriesInfo(
            name = m.name, poster = m.poster, backdrop = m.background, plot = m.description,
            cast = null, director = null, genre = null, releaseDate = m.releaseInfo, rating = m.imdbRating,
            episodes = bySeason,
        )
        val seasons = bySeason.keys.count { it > 0 }
        setMeta(m.releaseInfo, seasons.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.seasons, it, it) })
        seasonNumbers = bySeason.keys.toList()
        selectSeasonTab()
        updateSeasonTicks()
        refreshProgress()
        showSeason()
    }

    /** The season after the seasons were (re)built: the one asked for, else the one before, in range. */
    private fun selectSeasonTab() {
        wantSeason?.let { n ->
            val at = seasonNumbers.indexOf(n)
            if (at >= 0) {
                selectedSeason = at
                wantSeason = null
            }
        }
        selectedSeason = selectedSeason.coerceIn(0, seasonNumbers.lastIndex.coerceAtLeast(0))
        ui.seasonIndex = selectedSeason
    }

    /** Resume key / playable URL of an episode. */
    override fun episodeUrl(ep: Episode): String =
        if (stremio != null) Stremio.key(Stremio.TYPE_SERIES, stremioVideoIds[ep.id].orEmpty())
        else client!!.episodeUrl(ep.id, ep.containerExt)

    private suspend fun loadMovie() {
        val info = client!!.vodInfo(channel.streamId!!)
        trailerId = info.trailer ?: iptvMeta?.trailer
        if (info.trailer == null) iptvMeta?.let { bindTrailers(it.trailers) }
        showBackdrop(info.backdrop)
        val genres = splitGenres(info.genre)
        metaGenres = genres.take(TitleFacts.LINE_GENRES)
        setMeta(info.releaseDate, info.duration)
        setRatingChips(info.ageRating, info.rating ?: channel.rating)
        showCast(emptyList(), splitNames(info.cast))
        showCrew(splitNames(info.director))
        showGenreChips(genres, type = null)
        showFacts(TitleFacts.forIptv(info.releaseDate, info.country, info.video, appLocale()))
        setPlot(info.plot)
        showMovieButtons()
        afterIptvInfo(info.releaseDate, info.backdrop, info.trailer)
    }

    private suspend fun loadSeries() {
        val info = client!!.seriesInfo(channel.streamId!!)
        series = info
        trailerId = info.trailer ?: iptvMeta?.trailer
        if (info.trailer == null) iptvMeta?.let { bindTrailers(it.trailers) }
        showBackdrop(info.backdrop)
        val seasons = info.episodes.keys.size
        val genres = splitGenres(info.genre)
        metaGenres = genres.take(TitleFacts.LINE_GENRES)
        setMeta(info.releaseDate, seasons.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.seasons, it, it) })
        setRatingChips(info.ageRating, info.rating ?: channel.rating)
        showCast(emptyList(), splitNames(info.cast))
        showCrew(splitNames(info.director))
        showGenreChips(genres, type = null)
        showFacts(TitleFacts.forIptv(info.releaseDate, info.country, video = null, locale = appLocale()))
        setPlot(info.plot)
        afterIptvInfo(info.releaseDate, info.backdrop, info.trailer)
        // Specials (season 0) last, like the Stremio path.
        seasonNumbers = info.episodes.keys.sortedWith(compareBy({ it == 0 }, { it }))
        if (seasonNumbers.isEmpty()) {
            showEpisodesNote(R.string.no_episodes)
            return
        }
        selectSeasonTab()
        updateSeasonTicks()
        refreshProgress()
        showSeason()
    }

    // ── IPTV titles matched to Cinemeta (B10) ──

    private fun openIptvMatch(ch: ChannelEntity) {
        val streamId = ch.streamId?.toString() ?: return showTextTitle()
        if (ch.kind != Kind.MOVIE && ch.kind != Kind.SERIES) return showTextTitle()
        val tt = CinemetaMatch.cached(ch.playlistId, ch.kind, streamId)
        if (tt != null) {
            perf("cinemeta match known: $tt")
            iptvImdb = tt
            showLogo(listOf(StremioArt.metahubLogo(tt)), holdText = true)
            warmIptvMeta(tt)
            return
        }
        if (Titles.year(ch.name) == null) {
            showTextTitle()
            return
        }
        titleWait?.cancel()
        titleWait = lifecycleScope.launch {
            delay(TEXT_WAIT_MS)
            showTextTitle()
        }
        iptvLookup = lifecycleScope.launch {
            val found = lookUpIptv(ch, streamId, null)
            if (found == null) showTextTitle() else onIptvMatch(found)
        }
    }

    private suspend fun lookUpIptv(ch: ChannelEntity, streamId: String, year: Int?): String? = try {
        CinemetaMatch.imdbFor(app, ch.playlistId, ch.kind, streamId, ch.name, year)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Lumora", "cinemeta match failed", e)
        null
    }

    private fun onIptvMatch(tt: String) {
        perf("cinemeta match: $tt")
        iptvImdb = tt
        showLogo(listOf(StremioArt.metahubLogo(tt)))
        if (logoShown == null && logoJob?.isActive != true) showTextTitle()
    }

    private fun iptvType() = if (channel.kind == Kind.SERIES) Stremio.TYPE_SERIES else Stremio.TYPE_MOVIE

    private fun warmIptvMeta(tt: String) {
        val type = iptvType()
        lifecycleScope.launch {
            iptvMeta = try {
                app.stremio.meta(type, tt, saved = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    /**
     * The provider's info is on the page: the Cinemeta match now (off the first frame). A match gives
     * the logo, MetaHub's backdrop when the provider sent none, its trailers when the provider had none.
     */
    private fun afterIptvInfo(releaseDate: String?, backdrop: String?, trailer: String?) {
        if (stremio != null || !::channel.isInitialized) return
        val ch = channel
        val streamId = ch.streamId?.toString() ?: return
        val year = releaseDate?.trim()?.take(4)?.toIntOrNull()
        val running = iptvLookup
        composeView.post {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return@post
            lifecycleScope.launch {
                val tt = iptvImdb ?: running?.let { it.join(); iptvImdb } ?: lookUpIptv(ch, streamId, year)?.also { onIptvMatch(it) }
                    ?: return@launch
                if (backdrop.isNullOrBlank() && !hasBackdrop && artShown == null) showBackdrop(StremioArt.metahubBackdrop(tt))
                if (trailer == null) {
                    val meta = iptvMeta ?: try {
                        app.stremio.meta(iptvType(), tt, saved = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    iptvMeta = meta
                    meta?.let {
                        bindTrailers(it.trailers)
                        refreshSections()
                    }
                }
            }
        }
    }

    // ── The meta line, the IMDb mark and the callout ──

    private var metaRelease: String? = null
    private var metaExtra: String? = null
    private var metaCertification: String? = null
    private var metaScore: String? = null

    private fun setMeta(release: String?, extra: String?) {
        if (!::channel.isInitialized) return
        metaRelease = release
        metaExtra = extra
        renderMeta()
    }

    private fun renderMeta() {
        if (!::channel.isInitialized) return
        val kind = getString(if (channel.kind == Kind.SERIES) R.string.cine_title_series else R.string.cine_title_movie)
        val m = TitleFacts.metaLine(
            kind, metaRelease, Titles.year(channel.name), metaExtra, metaGenres,
            certification = metaCertification, score = metaScore,
        )
        playerSubtitle = m.subtitle
        ui.metaLine = m.line
    }

    /**
     * The IMDb mark (a Stremio title's rating) on the art; the certification and an IPTV provider's
     * own score are plain text in the meta line.
     */
    private fun setRatingChips(certification: String?, rating: String?) {
        val iptvScore = if (stremio == null) ratingLabel(rating)?.removePrefix("★")?.trim()?.takeIf { it.isNotEmpty() } else null
        if (certification != metaCertification || iptvScore != metaScore) {
            metaCertification = certification
            metaScore = iptvScore
            renderMeta()
        }
        ui.imdb = if (stremio != null) ratingLabel(rating)?.removePrefix("★")?.trim()?.takeIf { it.isNotEmpty() } else null
    }

    /**
     * One callout over the title, by priority: a premiere, a new episode, the next one soon, a new
     * season, a film not out yet, an award. News is the accent; an award is plain.
     */
    private fun updateCallout() {
        if (!::channel.isInitialized) return
        ui.callout = calloutText()?.let { (t, news) -> Callout(t, news) }
    }

    private fun calloutText(): Pair<String, Boolean>? {
        val now = System.currentTimeMillis()
        val meta = stremioMeta
        if (channel.kind == Kind.SERIES) {
            val all = series?.episodes?.values?.flatten().orEmpty()
            val aired = all.filter { !AirDates.upcoming(it.airDate, now) }
            val coming = all.filter { AirDates.upcoming(it.airDate, now) }
            val byDate = compareBy<Episode>({ it.airDate }, { it.season }, { it.number })
            if (aired.isEmpty()) {
                val first = coming.filter { it.season > 0 }.minWithOrNull(byDate) ?: coming.minWithOrNull(byDate)
                val date = first?.airDate
                    ?: meta?.released?.let { AirDates.parse(it) }?.takeIf { AirDates.upcoming(it, now) }
                if (date != null) return getString(R.string.r1_details_premieres, dayText(date)) to true
            } else {
                val newest = aired.filter { it.season > 0 && it.airDate != null }.maxWithOrNull(byDate)
                val newestAt = newest?.airDate
                if (newest != null && newestAt != null && now - newestAt <= NEW_EPISODE_MS && !watched.isWatched(episodeUrl(newest))) {
                    return getString(R.string.r1_details_new_episode) to true
                }
                if (feedNew.any { !watched.isWatched(it) }) return getString(R.string.r1_details_new_episode) to true
                val next = coming.filter { it.season > 0 }.minWithOrNull(byDate)
                val nextAt = next?.airDate
                if (next != null && nextAt != null) {
                    val lastSeason = aired.maxOfOrNull { it.season } ?: 0
                    val opensSeason = next.number == 1 && next.season > lastSeason
                    val wait = nextAt - now
                    if (opensSeason && wait <= NEW_SEASON_MS) return getString(R.string.r1_details_season_on, next.season, dayText(nextAt)) to true
                    if (!opensSeason && wait <= NEXT_EPISODE_MS) return getString(R.string.r1_details_next_episode_on, dayText(nextAt)) to true
                }
            }
        } else {
            val out = meta?.released?.let { AirDates.parse(it) }?.takeIf { AirDates.upcoming(it, now) }
            if (out != null) return getString(R.string.r1_details_out_on, shortDate(out)) to true
        }
        val won = meta?.awards?.trim()?.takeIf { it.startsWith("Won ", ignoreCase = true) }
            ?.substringBefore(". ")?.trim()?.trimEnd('.')?.takeIf { it.length > 4 }
        return won?.let { it to false }
    }

    /** "Fri, 14 Nov" (the year only when it isn't this one). */
    override fun dayText(ms: Long): String = android.text.format.DateUtils.formatDateTime(
        this, ms,
        android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY or
            android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
    )

    /** "2 Dec" (the year only when it isn't this one). */
    override fun shortDate(ms: Long): String = android.text.format.DateUtils.formatDateTime(
        this, ms, android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
    )

    // ── The synopsis ──

    private fun setPlot(text: String?) {
        val t = text?.trim().orEmpty()
        if (t != ui.plot) ui.plotExpanded = ui.plotExpanded && ui.plot == null
        ui.plot = t.ifEmpty { null }
    }

    // ── The quick actions ──

    /** The row: My List always; Watched (films), Trailer, Download and Share when they apply (P22). */
    private fun showActions(trailer: String? = null) {
        if (!::channel.isInitialized) return
        ui.showWatched = channel.kind == Kind.MOVIE
        updateWatchedAction()
        if (!actionSlotsFixed) {
            ui.trailer = trailer
            if (channel.kind == Kind.SERIES) {
                ui.showDownload = stremio != null || client != null
                updateSeasonDownload()
            }
            ui.showShare = shareImdb() != null
            actionSlotsFixed = true
        }
        ui.actionsShown = true
    }

    private fun shareImdb(): String? =
        stremio?.second?.substringBefore(':')?.takeIf { it.startsWith("tt") } ?: stremioMeta?.imdbId?.takeIf { it.startsWith("tt") }

    private fun updateWatchedAction() {
        if (!::channel.isInitialized || channel.kind != Kind.MOVIE) return
        ui.watchedOn = watched.isWatched(channel.url)
    }

    override fun onToggleList() {
        if (!::channel.isInitialized) return
        favorite = !favorite
        ui.favorite = favorite
        lifecycleScope.launch { repo.setFavorite(channel.playlistId, channel.url, favorite, channel) }
        // Added to My List: the show is followed now, its notifications switch can come (P3).
        if (favorite) updateNotifyRow(reveal = false, asked = true)
    }

    override fun onToggleWatched() {
        if (!::channel.isInitialized) return
        watched.set(channel.url, !watched.isWatched(channel.url))
        updateWatchedAction()
    }

    /** "Play on that device" (the owner, 2026-12-26), from the page: the TV goes on where this was left, without starting it here. */
    override fun onPlayOn() {
        if (!::channel.isInitialized) return
        val tvs = app.sync.peers.all().filter { it.tv }
        when (tvs.size) {
            0 -> followPaired()
            1 -> playOn(tvs.first())
            else -> ui.showMenu(MENU_PLAY, tvs.map { tv -> tv.name to { playOn(tv) } })
        }
    }

    private fun playOn(tv: com.fahadali.lumora.data.sync.SyncPeer) {
        val item = if (channel.kind == Kind.SERIES) playTarget?.let { queueItems(listOf(it)).firstOrNull() }
        else PlayerActivity.QueueItem(channel.name, if (stremio != null) playerSubtitle else channel.groupTitle, channel.url, channel.logo, channel.id)
        if (item == null) {
            snack(R.string.details_no_episodes)
            return
        }
        snack(R.string.cast_looking)
        lifecycleScope.launch {
            val left = repo.progressFor(channel.playlistId, item.url)
            // Last time's source, if there is one: the TV starts at once then.
            val source = if (stremio == null) null else app.stremioFor(channel.playlistId).recall(item.url)
            val ok = app.sync.send(tv.id, com.fahadali.lumora.data.sync.SyncHub.Title(
                channel.playlistId, item.url, if (channel.kind == Kind.SERIES) Kind.SERIES else Kind.MOVIE, item.title, item.subtitle, item.poster,
                left?.positionMs ?: 0, left?.durationMs ?: 0, source,
            ))
            snack(getString(if (ok) R.string.devices_plays_on else R.string.devices_plays_not, tv.name))
        }
    }

    private fun followPaired() {
        ui.playsOn = app.sync.peers.all().any { it.tv }
    }

    override fun onTrailer() {
        val id = ui.trailer ?: return
        com.fahadali.lumora.ui.common.Trailers.open(this, id)
    }

    override fun onTrailerCard(id: String) {
        com.fahadali.lumora.ui.common.Trailers.open(this, id)
    }

    override fun onShare() {
        val imdb = shareImdb() ?: return
        val text = "${Titles.clean(channel.name)} · https://www.imdb.com/title/$imdb/"
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    override fun onDownload() {
        if (!::channel.isInitialized) return
        if (channel.kind == Kind.SERIES) onSeasonDownloadTapped() else onMovieDownloadTapped()
    }

    // ── Play ──

    override fun onPlay() {
        val go = playAction
        if (go != null) {
            go()
            return
        }
        when {
            ui.loading -> snack(R.string.r2d_episodes_loading)
            ui.error?.retry == true -> snack(ui.error!!.message)
            else -> snack(R.string.details_no_episodes)
        }
    }

    /** "Play best" on: a long-press on Play offers "Choose source…". */
    override fun onPlayLong() {
        if (!::channel.isInitialized || stremio == null || !com.fahadali.lumora.data.stremio.SourcePrefs.playBest(this)) return
        ui.showMenu(MENU_PLAY, listOf(getString(R.string.choose_source) to { onPickSource() }))
    }

    override fun onPickSource() {
        if (!::channel.isInitialized || stremio == null) return
        val play = if (channel.kind == Kind.SERIES) playTarget?.let(::episodePlay) else moviePlay()
        play?.let { ResumeChoice.chooseFromList(this, it) }
    }

    /**
     * The list of sources has its own half of Play on every Stremio title with something to play. It was only there when Play
     * started a source by itself; without it the button looked unfinished (the owner, 2026-12-24).
     */
    private fun followPickable() {
        if (!::channel.isInitialized) return
        followPaired()
        val url = if (channel.kind == Kind.SERIES) playTarget?.let(::episodeUrl) else channel.url
        ui.pickable = stremio != null && url != null
    }

    private suspend fun showMovieButtons() {
        if (movieButtonsShown) return
        movieButtonsShown = true
        perf("play button shown")
        playAction = { playMovie() }
        if (stremio != null || client != null) {
            ui.showDownload = true
            followMovieDownload()
        }
        refreshProgress()
    }

    private suspend fun refreshProgress() {
        if (!::channel.isInitialized) return
        if (channel.kind == Kind.MOVIE) {
            val p = repo.progressFor(channel.playlistId, channel.url)
            val known = p != null && p.durationMs > 0
            followPickable()
            ui.playLabel = when {
                p == null -> getString(R.string.play)
                known -> getString(R.string.action_resume)
                else -> getString(R.string.resume_from, formatTime(p.positionMs))
            }
            val startOver: (() -> Unit)? = if (p == null) null else ({
                lifecycleScope.launch {
                    repo.saveProgress(channel.playlistId, channel.url, 0, 0)
                    playMovie()
                }
                Unit
            })
            if (p != null && known) showWhere(p.positionMs.toFloat() / p.durationMs, timeLeft(p), startOver)
            else showWhere(null, null, startOver)
        } else if (series != null) {
            val all = series!!.episodes.values.flatten()
            progress = repo.progressFor(channel.playlistId, all.map { episodeUrl(it) })
            ui.progress = progress
            progressLoaded = true
            updateSeriesButton(all)
        }
    }

    /** Where you are, under Play: the bar (null: none), one line, and Start over. */
    private fun showWhere(fraction: Float?, line: String?, startOver: (() -> Unit)? = null, startOverLabel: String? = null) {
        whereDecided = true
        ui.whereHold = null
        ui.where = if (fraction != null || line != null || startOver != null) Where(fraction, line, startOver, startOverLabel) else null
    }

    /** A started series: where-you-are's place is held from the first frames (its bar too). */
    private fun reserveWhere(ch: ChannelEntity) {
        if (ch.kind != Kind.SERIES || ch.playlistId <= 0) return
        val showId = ch.id.takeIf { it > 0 }
        val prefix = stremio?.second?.let { Stremio.key(Stremio.TYPE_SERIES, "$it:") }
        if (showId == null && prefix == null) return
        lifecycleScope.launch {
            val rows = try {
                app.database.progress().forShow(ch.playlistId, showId, prefix)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (whereDecided || rows.isEmpty()) return@launch
            ui.whereHold = rows.any { it.durationMs > 0 }
        }
    }

    private fun timeLeft(p: WatchProgressEntity): String {
        val minutes = ((p.durationMs - p.positionMs + 59_999L) / 60_000L).coerceAtLeast(1L).toInt()
        return when {
            minutes < 60 -> getString(R.string.minutes_left, minutes)
            minutes % 60 == 0 -> getString(R.string.r1_details_whole_hours_left, minutes / 60)
            else -> getString(R.string.r1_details_hours_left, minutes / 60, minutes % 60)
        }
    }

    /**
     * Series: Play for where the user actually is: the newest part-played unwatched episode, else
     * the first unwatched after the furthest watched, else "Watch again". Specials never count.
     */
    private fun updateSeriesButton(all: List<Episode>) {
        updateCallout()
        val aired = all.filter { !AirDates.upcoming(it.airDate) }
        ui.showAny = aired.count { it.season > 0 } >= EpisodeOrder.ANY_FROM
        val order = aired.filter { it.season != 0 }.sortedWith(compareBy({ it.season }, { it.number }))
            .ifEmpty { aired.sortedWith(compareBy({ it.season }, { it.number })) }
        if (order.isEmpty()) {
            ui.playShown = false
            showWhere(null, null)
            return
        }
        ui.playShown = true
        fun done(ep: Episode) = watched.isWatched(episodeUrl(ep))
        val inProgress = order.mapNotNull { ep -> progress[episodeUrl(ep)]?.takeIf { !done(ep) }?.let { ep to it } }
            .maxByOrNull { it.second.updatedAt }
        val furthestWatched = order.indexOfLast { done(it) }
        val nextUnwatched = order.drop(furthestWatched + 1).firstOrNull { !done(it) }
        val allWatched = order.all { done(it) }
        val target = inProgress?.first ?: nextUnwatched ?: order.first()
        playTarget = target
        ui.playTarget = target.season to target.number
        val label = when {
            inProgress != null && inProgress.second.durationMs > 0 -> getString(R.string.cine_title_resume_episode, target.season, target.number)
            allWatched -> getString(R.string.watch_again)
            else -> getString(R.string.cine_title_play_episode, target.season, target.number)
        }
        if (ui.playLabel != label) perf("play button shown: $label")
        ui.playLabel = label
        followPickable()
        val part = inProgress?.second
        when {
            part != null && part.durationMs > 0 -> showWhere(
                part.positionMs.toFloat() / part.durationMs,
                "${getString(R.string.r1_details_quoted, target.title)} · ${timeLeft(part)}",
                startOver = {
                    val url = episodeUrl(target)
                    lifecycleScope.launch {
                        repo.saveProgress(channel.playlistId, url, 0, 0)
                        progress = progress - url
                        ui.progress = progress
                        playEpisode(target)
                    }
                },
                startOverLabel = getString(R.string.r1_details_restart_episode),
            )
            part != null -> showWhere(null, getString(R.string.r1_details_up_next, getString(R.string.r1_details_quoted, target.title)))
            else -> showWhere(null, null)
        }
        // Opened fresh: on the season you are in (once; after that the seasons are the user's).
        if (!seasonChosen) {
            seasonChosen = true
            val at = seasonNumbers.indexOf(target.season)
            if (at >= 0 && at != selectedSeason) pickSeason(at, user = false)
        }
        playAction = {
            val season = seasonNumbers.indexOf(target.season)
            if (season >= 0 && season != selectedSeason) pickSeason(season, user = false)
            playEpisode(target, resume = inProgress != null)
        }
    }

    private fun playMovie() {
        val st = stremio
        val sub = if (st != null) playerSubtitle else channel.groupTitle
        val item = PlayerActivity.QueueItem(channel.name, sub, channel.url, channel.logo, channel.id)
        if (st != null) {
            val name = Titles.clean(channel.name)
            val play = ResumeChoice.Play(channel.playlistId, listOf(item), 0, st.first, st.second, name, downloadTitle = name)
            lifecycleScope.launch {
                if (repo.progressFor(channel.playlistId, item.url) == null) ResumeChoice.pick(this@DetailsActivity, play)
                else ResumeChoice.ask(this@DetailsActivity, play)
            }
            return
        }
        beforeXtreamPlay { startActivity(PlayerActivity.queueIntent(this, channel.playlistId, listOf(item), 0, resume = true)) }
    }

    private fun moviePlay(): ResumeChoice.Play? {
        val st = stremio ?: return null
        val name = Titles.clean(channel.name)
        return ResumeChoice.Play(
            channel.playlistId, listOf(PlayerActivity.QueueItem(channel.name, playerSubtitle, channel.url, channel.logo, channel.id)), 0,
            st.first, st.second, name, downloadTitle = name,
        )
    }

    private fun queueItems(eps: List<Episode>) = eps.map {
        PlayerActivity.QueueItem(
            title = getString(R.string.episode_n_title, it.number, it.title),
            subtitle = "${channel.name} · ${getString(R.string.season_n, it.season)}",
            url = episodeUrl(it),
            poster = it.image ?: channel.logo,
            detailsChannelId = channel.id,
        )
    }

    private fun episodePlay(ep: Episode): ResumeChoice.Play? {
        if (stremio == null) return null
        val eps = showQueue(ep)
        val queue = queueItems(eps)
        val at = eps.indexOf(ep).takeIf { it >= 0 } ?: return null
        val short = getString(R.string.episode_short, ep.season, ep.number)
        return ResumeChoice.Play(
            channel.playlistId, queue, at, Stremio.TYPE_SERIES, stremioVideoIds[ep.id].orEmpty(),
            short, downloadTitle = "${Titles.clean(channel.name)} · $short", downloadSubtitle = queue[at].title,
        )
    }

    /** The whole show in watching order, so "next episode" carries on into the next season; nothing unaired. */
    private fun showQueue(ep: Episode): List<Episode> =
        (series?.episodes?.let { EpisodeOrder.whole(it, ep.season) { e -> e.number } }?.takeIf { ep in it }
            ?: series?.episodes?.get(ep.season) ?: currentEpisodes())
            .filter { it == ep || !AirDates.upcoming(it.airDate) }
            .let { EpisodeOrder.around(it, ep) }

    private fun playEpisode(ep: Episode, resume: Boolean = false) {
        val eps = showQueue(ep)
        val queue = queueItems(eps)
        val at = eps.indexOf(ep)
        if (stremio != null) {
            val play = episodePlay(ep) ?: return
            if (progress[queue[at].url] == null) ResumeChoice.pick(this, play) else ResumeChoice.ask(this, play, resume)
            return
        }
        beforeXtreamPlay { startActivity(PlayerActivity.queueIntent(this, channel.playlistId, queue, at, resume = resume)) }
    }

    /** One of its episodes by chance, and by chance again after it. */
    override fun onAnyEpisode() {
        val eps = EpisodeOrder.any(series?.episodes?.values?.flatten().orEmpty(), { it.season }, { it.airDate })
        val ep = eps.firstOrNull() ?: return
        val queue = queueItems(eps)
        if (stremio == null) {
            beforeXtreamPlay { startActivity(PlayerActivity.queueIntent(this, channel.playlistId, queue, 0, shuffled = true)) }
            return
        }
        val short = getString(R.string.episode_short, ep.season, ep.number)
        ResumeChoice.pick(this, ResumeChoice.Play(
            channel.playlistId, queue, 0, Stremio.TYPE_SERIES, stremioVideoIds[ep.id].orEmpty(), short,
            downloadTitle = "${Titles.clean(channel.name)} · $short", downloadSubtitle = queue[0].title, shuffled = true,
        ))
    }

    /** Playing from an Xtream account while its one-connection download runs: ask first. */
    private fun beforeXtreamPlay(go: () -> Unit) {
        val running = app.downloads.singleConnectionRunning()
        if (client == null || running == null) return go()
        ui.dialog = DetailsDialog(
            title = getString(R.string.download_running_title),
            message = getString(R.string.download_running_message, running.title),
            confirm = getString(R.string.download_pause_and_play),
            onConfirm = { app.downloads.pause(running.id); go() },
            dismiss = getString(R.string.play_anyway),
            onDismiss = go,
        )
    }

    // ── Sections ──

    /**
     * The sections this title has, in tab order: a film's "Details & cast | More like this", a
     * series' "Episodes | More like this | Details & cast". An empty section isn't added. The one on
     * screen stays (a fold, process death), else the first.
     */
    private fun buildSections() {
        if (!::channel.isInitialized) return
        val isSeries = channel.kind == Kind.SERIES
        val more = stremio != null || channel.groupTitle.isNotBlank()
        val details = detailsHasContent()
        val list = buildList {
            if (isSeries) {
                add(DetailsSection.EPISODES)
                if (more) add(DetailsSection.MORE)
                if (details) add(DetailsSection.DETAILS)
            } else {
                if (details) add(DetailsSection.DETAILS)
                if (more) add(DetailsSection.MORE)
            }
        }
        sections = list
        val want = DetailsHandoff.ownSection(list, section)
        section = want
        ui.sectionLabels = list.associateWith { sectionLabel(it) }
        ui.relatedTitle = relatedTitle()
        ui.sections = list
        ui.section = want
        applySection()
    }

    private fun refreshSections() {
        if (sections.isNotEmpty()) buildSections()
    }

    private fun detailsHasContent(): Boolean =
        ui.cast.isNotEmpty() || ui.crew != null || ui.trailers.isNotEmpty() || ui.genres.isNotEmpty() || ui.facts.isNotEmpty() || ui.moreFrom != null || ui.filmSeries != null

    private fun sectionLabel(s: DetailsSection): String = when (s) {
        DetailsSection.EPISODES -> getString(R.string.episodes)
        DetailsSection.MORE -> getString(R.string.r1_details_more_like_this)
        DetailsSection.DETAILS -> getString(if (stremio != null) R.string.cine_title_details_cast else R.string.cine_title_details)
    }

    private fun relatedTitle(): String =
        if (stremio != null || channel.groupTitle.isBlank()) getString(R.string.r1_details_more_like_this)
        else getString(R.string.r1_details_more_in, channel.groupTitle.trim())

    override fun onSection(s: DetailsSection) {
        if (s == section || s !in sections) return
        section = s
        ui.section = s
        applySection()
    }

    private fun applySection() {
        val epi = onEpisodes
        ui.findShown = epi && EpisodeRows.needsFind(currentEpisodes().size)
        ui.noMatch = epi && ui.query.isNotBlank() && ui.episodes.isEmpty()
    }

    // ── Seasons and episodes ──

    private fun currentEpisodes(): List<Episode> =
        seasonNumbers.getOrNull(selectedSeason)?.let { series?.episodes?.get(it) }.orEmpty()

    /** Season tabs, with a tick once every episode in the season is watched. */
    private fun updateSeasonTicks() {
        val s = series ?: return
        if (seasonNumbers.isEmpty()) return
        val done = watched.keys.value
        ui.seasons = seasonNumbers.map { n ->
            val label = if (n == 0) getString(R.string.specials) else getString(R.string.season_n, n)
            val eps = s.episodes[n].orEmpty()
            SeasonTab(n, label, eps.isNotEmpty() && eps.all { episodeUrl(it) in done })
        }
    }

    override fun onSeason(index: Int) = pickSeason(index, user = true)

    private var ratingsImdb: String? = null

    override fun onRatings() {
        val list = ui.ratings
        ComposeSheet.show(this) { close ->
            Ratings(list, ratingsImdb, seasonsDown = false, androidx.compose.ui.Modifier.navigationBarsPadding()) { e ->
                close {
                    pickSeason(seasonNumbers.indexOf(e.season), user = true)
                    ui.jumpTo = e.season to e.number
                }
            }
        }
    }

    private fun pickSeason(index: Int, user: Boolean) {
        if (index !in seasonNumbers.indices) return
        val changed = index != selectedSeason
        selectedSeason = index
        ui.seasonIndex = index
        if (user) wantSeason = null
        if (changed && ui.query.isNotEmpty()) ui.query = ""
        showSeason()
    }

    /** The selected season's episodes (or what Find an episode matched): a lazy list builds only what shows. */
    private fun showSeason() {
        val all = currentEpisodes()
        updateSeasonDownload()
        val q = ui.query
        val shown = if (q.isNotBlank()) EpisodeRows.find(all, q, { it.number }, { it.title }) else all
        if (!EpisodeRows.needsFind(all.size) && q.isNotEmpty()) ui.query = ""
        ui.episodes = shown
        applySection()
        perf("episodes shown: ${shown.size} of ${all.size}")
        maybeApplyScroll()
    }

    override fun onQuery(q: String) {
        if (q == ui.query) return
        ui.query = q
        showSeason()
    }

    override fun onSeasonLong(index: Int) {
        val season = seasonNumbers.getOrNull(index) ?: return
        val urls = seasonUrls(season)
        if (urls.isEmpty()) {
            snack(R.string.not_out_yet)
            return
        }
        val actions = buildList<Pair<String, () -> Unit>> {
            if (urls.any { !watched.isWatched(it) }) add(getString(R.string.r1_details_mark_season_watched) to { markAll(urls, true) })
            if (urls.any { watched.isWatched(it) }) add(getString(R.string.r1_details_mark_season_unwatched) to { markAll(urls, false) })
        }
        ui.showMenu("$MENU_SEASON$index", actions)
    }

    override fun aired(ep: Episode) = !AirDates.upcoming(ep.airDate)

    private fun seasonUrls(season: Int): List<String> =
        series?.episodes?.get(season).orEmpty().filter(::aired).map(::episodeUrl)

    /** Ticks (or unticks) [targets] at once, then says how many, with Undo (only the ones that changed). */
    private fun markAll(targets: List<String>, on: Boolean) {
        val store = watched
        val changed = targets.filter { store.isWatched(it) != on }
        if (changed.isEmpty()) return
        store.setAll(changed, on)
        val text = resources.getQuantityString(
            if (on) R.plurals.r1_details_marked_watched else R.plurals.r1_details_marked_unwatched, changed.size, changed.size,
        )
        snack(text, getString(R.string.undo)) { store.setAll(changed, !on) }
    }

    override fun onEpisode(ep: Episode) {
        if (!aired(ep)) notOutYet(ep) else playEpisode(ep)
    }

    /**
     * An episode's long-press (P25): Remind me for one not out yet, watched / unwatched, everything
     * before it, the whole season, and Download (once it is out and not on the phone already).
     */
    override fun onEpisodeLong(ep: Episode) {
        val url = episodeUrl(ep)
        val on = watched.isWatched(url)
        val out = aired(ep)
        val actions = buildList<Pair<String, () -> Unit>> {
            if (!out && feedEpisodeOf(ep) != null) {
                add(getString(if (reminderSet(ep)) R.string.r2e_cancel_reminder else R.string.r2e_remind_me) to { toggleReminder(ep) })
            }
            add(getString(if (on) R.string.mark_unwatched else R.string.mark_watched) to { watched.set(url, !on) })
            val order = series?.episodes?.let { EpisodeOrder.whole(it, ep.season) { e -> e.number } }.orEmpty()
            val at = order.indexOfFirst { it.season == ep.season && it.id == ep.id }
            val previous = if (at > 0) order.take(at).filter(::aired).map(::episodeUrl) else emptyList()
            if (previous.any { !watched.isWatched(it) }) add(getString(R.string.r1_details_mark_previous) to { markAll(previous, true) })
            val season = seasonUrls(ep.season)
            if (season.isNotEmpty()) {
                val all = season.all { watched.isWatched(it) }
                add(getString(if (all) R.string.r1_details_mark_season_unwatched else R.string.r1_details_mark_season_watched) to {
                    markAll(season, !all)
                })
            }
            if (out && episodeDownloads[url]?.isCopy != true) add(getString(R.string.download) to { downloadEpisode(ep) })
        }
        ui.showMenu(episodeMenuKey(ep), actions)
    }

    private fun episodeLabel(ep: Episode) = "${Titles.clean(channel.name)} · ${getString(R.string.episode_short, ep.season, ep.number)}"

    private fun downloadEpisode(ep: Episode) {
        val url = episodeUrl(ep)
        val label = episodeLabel(ep)
        if (stremio != null) downloadPicker(label, Stremio.TYPE_SERIES, stremioVideoIds[ep.id].orEmpty(), label, ep.title, url, still = ep.image)
        else downloadXtream(url, label, ep.title, url, ep)
    }

    /** An episode's download button: start it; on its way, Downloads; on the phone, play / delete it. */
    override fun onEpisodeDownload(ep: Episode) {
        val d = episodeDownloads[episodeUrl(ep)]
        when (d?.state) {
            DownloadItem.State.DONE -> ui.showMenu(episodeDownloadMenuKey(ep), listOf(
                getString(R.string.play_downloaded) to { playDownloadedEpisode(d, ep) },
                getString(R.string.delete_download) to {
                    app.downloads.delete(d.id)
                    snack(R.string.download_deleted)
                },
            ))
            DownloadItem.State.RUNNING, DownloadItem.State.QUEUED, DownloadItem.State.PAUSED, DownloadItem.State.FAILED ->
                startActivity(DownloadsActivity.intent(this, channel.url))
            null -> downloadEpisode(ep)
        }
    }

    private fun localSource(d: DownloadItem, uri: String) = StreamItem(
        addonName = DownloadsActivity.LOCAL_ADDON, name = d.title, title = d.subtitle, url = uri,
        infoHash = null, ytId = null, externalUrl = null, headers = emptyMap(), bingeGroup = null, filename = null,
    )

    /**
     * A downloaded episode plays as the episode: its key and this title's profile, the file as its
     * picked source. An IPTV one too (W6-POLISH): it used to play under its file:// url, so it
     * resumed, ticked and showed in Continue watching as a stray file instead of the episode.
     * The show's other downloaded episodes come after it in order, each from its own file, like
     * Downloads' Play ([DownloadPlayback.episodesWith]), and the queue never grows online from
     * here: a lone IPTV one plays alone, as it did under its file url (the player keeps it so,
     * QueuePlay.mayGrowOnline). Grown into the show's online urls, Next and autoplay streamed the
     * provider's copy of the next episode even when it was downloaded too, on mobile data as well.
     */
    private fun playDownloadedEpisode(d: DownloadItem, ep: Episode) {
        // The page's own words for the episodes it knows (main thread: episodeUrl reads page state).
        val onPage = series?.episodes?.values?.flatten().orEmpty().associateBy(::episodeUrl)
        val all = app.downloads.items.value
        lifecycleScope.launch {
            // The files are looked for off the main thread (a folder the user picked is a content query each).
            val files = withContext(Dispatchers.IO) {
                DownloadPlayback.episodesWith(all, d)
                    .map { if (it.key == d.key) d else it }
                    .let { run -> if (run.none { it.key == d.key }) listOf(d) else run }
                    .mapNotNull { e -> app.downloads.fileUri(e)?.let { e to it } }
            }
            val at = files.indexOfFirst { it.first.key == d.key }
            if (at < 0) return@launch snack(R.string.download_missing, long = true)
            val queue = files.map { (e, _) ->
                val pe = if (e.key == d.key) ep else onPage[e.key]
                if (pe != null) queueItems(listOf(pe)).first().copy(url = e.key)
                else PlayerActivity.QueueItem(e.title, e.subtitle.orEmpty(), e.key, e.still ?: e.poster ?: channel.logo, channel.id)
            }
            val streams = files.associate { (e, uri) -> e.key to localSource(e, uri) }
            startActivity(PlayerActivity.queueIntent(this@DetailsActivity, channel.playlistId, queue, at, streams))
        }
    }

    // ── Reminders (P4) ──

    private fun feedEpisodeOf(ep: Episode): FeedEpisode? {
        if (stremio == null || !::channel.isInitialized || channel.playlistId <= 0) return null
        val at = ep.airDate ?: return null
        val videoId = stremioVideoIds[ep.id]?.takeIf { it.isNotBlank() } ?: return null
        return FeedEpisode(
            showKey = channel.url, showName = Titles.clean(channel.name), poster = channel.logo,
            logo = logoShown, season = ep.season, episode = ep.number, title = ep.title, still = ep.image,
            releasedMs = at, videoId = videoId,
        )
    }

    override fun reminderSet(ep: Episode): Boolean {
        if (!::channel.isInitialized) return false
        val videoId = stremioVideoIds[ep.id]?.takeIf { it.isNotBlank() } ?: return false
        return EpisodeReminders.isSet(this, channel.playlistId, videoId)
    }

    private fun toggleReminder(ep: Episode) {
        val fe = feedEpisodeOf(ep) ?: return
        val pid = channel.playlistId
        if (EpisodeReminders.isSet(this, pid, fe.videoId)) {
            EpisodeReminders.cancel(this, pid, fe.videoId)
            snack(getString(R.string.reminder_cancelled), getString(R.string.undo)) { EpisodeReminders.set(this, pid, fe) }
        } else {
            ensureNotificationPermission()
            EpisodeReminders.set(this, pid, fe)
            snack(getString(R.string.r2e_reminder_set_on, dayText(fe.releasedMs)), getString(R.string.undo)) {
                EpisodeReminders.cancel(this, pid, fe.videoId)
            }
        }
    }

    private fun notOutYet(ep: Episode) {
        if (feedEpisodeOf(ep) == null) return snack(R.string.not_out_yet)
        val set = reminderSet(ep)
        snack(getString(R.string.not_out_yet), getString(if (set) R.string.r2e_cancel_reminder else R.string.r2e_remind_me)) { toggleReminder(ep) }
    }

    private fun followReminders() {
        if (stremio == null) return
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                EpisodeReminders.changes(this@DetailsActivity).collect { ui.remindersVersion++ }
            }
        }
    }

    // ── New episodes of a followed show (P3, P20) ──

    private fun followEpisodeFeed() {
        if (stremio == null || channel.playlistId <= 0) return
        val f = EpisodeFeeds.of(app, channel.playlistId)
        feed = f
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                f.state.collect { s ->
                    if (s == null) return@collect
                    val fresh = f.newEpisodeKeys(channel.url)
                    if (fresh.isNotEmpty()) {
                        feedNew = feedNew + fresh
                        f.markSeen(channel.url)
                        updateCallout()
                    }
                    ui.notifyOn = f.notifyOn(channel.url)
                }
            }
        }
    }

    /**
     * "Notify me about new episodes" (P3): a followed Stremio series whose feed can tell. It comes with
     * the actions or the info ([reveal]), or when the user just added the show to My List ([asked]):
     * never later by itself.
     */
    private fun updateNotifyRow(reveal: Boolean, asked: Boolean = false) {
        val f = feed ?: return
        if (ui.notifyShown) {
            ui.notifyOn = f.notifyOn(channel.url)
            return
        }
        if (!reveal && !asked) return
        if (f.state.value?.available == false) return
        val follows = favorite || progress.isNotEmpty() || series?.episodes?.values?.flatten().orEmpty().any { watched.isWatched(episodeUrl(it)) }
        if (!follows) return
        ui.notifyOn = f.notifyOn(channel.url)
        ui.notifyShown = true
    }

    override fun onNotify(on: Boolean) {
        val f = feed ?: return
        if (on) ensureNotificationPermission()
        f.setNotify(channel.url, on)
        ui.notifyOn = on
        if (on) snack(R.string.r2d_notify_on)
    }

    // ── Downloads ──

    private fun downloadPicker(
        title: String, type: String, id: String, label: String, subtitle: String?, key: String,
        still: String? = null, onPicked: ((StreamItem) -> Unit)? = null,
    ) {
        com.fahadali.lumora.ui.stremio.SourcesSheet.show(
            this, getString(R.string.download_title, title), type, id,
            repo = app.stremioFor(channel.playlistId),
            downloadMode = true,
        ) { s -> if (onPicked != null) onPicked(s) else download(s, label, subtitle, key, still) }
    }

    private fun download(s: StreamItem, title: String, subtitle: String?, key: String, still: String? = null) {
        ensureNotificationPermission()
        queued(app.downloads.enqueueResult(DownloadItem.of(s, title, subtitle, channel.logo, key, channel.playlistId, channel.id, still = still)))
    }

    /**
     * What the Download did, in honest words ([DownloadFaceRules.notice]): "Added to Downloads",
     * "Downloading again" (a failed copy of the same source started over), or "Already
     * downloading · View" / "Already downloaded · View".
     */
    private fun queued(r: EnqueueResult) = say(DownloadFaceRules.notice(r))

    private fun say(n: DownloadFaceRules.Notice) {
        if (n.view) snack(getString(n.text), getString(R.string.view)) { openDownloads() }
        else snack(n.text)
    }

    /** Downloads: a show's own episodes for a series. */
    private fun openDownloads() =
        startActivity(DownloadsActivity.intent(this, if (channel.kind == Kind.SERIES) channel.url else null))

    private fun xtreamEpisodeItem(ep: Episode, ua: String): DownloadItem {
        val url = episodeUrl(ep)
        return DownloadItem.ofLink(
            url, episodeLabel(ep), ep.title, channel.logo, url, channel.playlistId, channel.id, mapOf("User-Agent" to ua), connections = 1,
            showKey = channel.url, showTitle = Titles.clean(channel.name), season = ep.season, episode = ep.number,
            still = ep.image,
        )
    }

    /** An Xtream film / episode: its own link, the playlist's User-Agent, ONE connection. */
    private fun downloadXtream(url: String, title: String, subtitle: String?, key: String, ep: Episode? = null) {
        ensureNotificationPermission()
        lifecycleScope.launch {
            val ua = repo.getPlaylist(channel.playlistId)?.userAgent ?: com.fahadali.lumora.data.PlaylistRepository.DEFAULT_USER_AGENT
            queued(app.downloads.enqueueResult(
                if (ep != null) xtreamEpisodeItem(ep, ua)
                else DownloadItem.ofLink(url, title, subtitle, channel.logo, key, channel.playlistId, channel.id, mapOf("User-Agent" to ua), connections = 1),
            ))
        }
    }

    private fun seasonAired(): List<Episode> = currentEpisodes().filter(::aired).sortedBy { it.number }

    /** The series' Download: the selected season (all on the phone: Downloads; else one question). */
    private fun onSeasonDownloadTapped() {
        if (series == null) {
            when {
                ui.loading -> snack(R.string.r2d_episodes_loading)
                ui.error?.retry == true -> snack(ui.error!!.message)
                else -> snack(R.string.details_no_episodes)
            }
            return
        }
        val aired = seasonAired()
        if (aired.isEmpty()) return snack(R.string.not_out_yet)
        val state = EpisodeRows.season(aired.map(::episodeUrl), episodeDownloads)
        val missing = aired.filter { episodeUrl(it) in state.missing }
        if (missing.isEmpty()) {
            startActivity(DownloadsActivity.intent(this, channel.url))
            return
        }
        val season = seasonNumbers.getOrNull(selectedSeason) ?: return
        val count = resources.getQuantityString(R.plurals.r2d_season_ask_count, missing.size, missing.size)
        val message = when {
            !app.isMetered() -> count
            app.downloads.wifiOnly.value -> "$count\n\n${getString(R.string.r2d_season_ask_wifi)}"
            else -> "$count\n\n${getString(R.string.r2d_season_ask_metered)}"
        }
        ui.dialog = DetailsDialog(
            title = if (season == 0) getString(R.string.r2d_specials_ask) else getString(R.string.r2d_season_ask, season),
            message = message,
            confirm = getString(R.string.download),
            onConfirm = { downloadSeason(missing) },
            dismiss = getString(R.string.cancel),
        )
    }

    /**
     * A season's missing episodes, E1 first. Xtream: each one's own link. Stremio: the user picks the
     * first one's source; the rest follow it (autoPick), one after another, on the app's scope.
     * Said at once after the pick (W6-POLISH): the first one's word and that the others' sources are
     * being looked for ([DownloadFaceRules.seasonStart]); then, once everything was asked, how many
     * were really queued (added, or a failed one started again), else why none was (on its way,
     * already here), and how many had no source. Never over a playing video: that last word waits
     * for this page ([heldSeasonNotice]).
     */
    private fun downloadSeason(missing: List<Episode>) {
        if (missing.isEmpty()) return
        ensureNotificationPermission()
        val ch = channel
        val lumora = app
        // Here when the page is still in front; else wherever the user is now (the Hud), except
        // the player (like Downloads' own notices): this page says it when it's back.
        fun post(text: String, view: Boolean) {
            val front = lumora.frontActivity
            when {
                front === this@DetailsActivity && !isDestroyed -> sayHere(SeasonNotice(text, view, ch.url))
                front is PlayerActivity -> if (!isDestroyed) heldSeasonNotice = SeasonNotice(text, view, ch.url)
                else -> {
                    val where = front ?: lumora
                    if (view) Hud.show(where, text, lumora.getString(R.string.view)) {
                        where.startActivity(DownloadsActivity.intent(where, ch.url).addFlags(if (front == null) Intent.FLAG_ACTIVITY_NEW_TASK else 0))
                    } else Hud.show(where, text)
                }
            }
        }
        fun announce(results: List<EnqueueResult>, noSource: Int) {
            val s = DownloadFaceRules.season(results)
            val none = if (noSource > 0) lumora.resources.getQuantityString(R.plurals.r2d_season_no_source, noSource, noSource) else null
            when {
                s.count > 0 -> {
                    val text = lumora.resources.getQuantityString(R.plurals.r2d_season_downloading, s.count, s.count)
                    post(if (none != null) lumora.getString(R.string.w6p_notice_join, text, none) else text, view = true)
                }
                s.why != null -> {
                    val text = lumora.getString(s.why.text)
                    post(if (none != null) lumora.getString(R.string.w6p_notice_join, text, none) else text, view = s.why.view)
                }
                none != null -> post(none, view = false)
            }
        }
        if (stremio == null) {
            lifecycleScope.launch {
                val ua = repo.getPlaylist(ch.playlistId)?.userAgent ?: com.fahadali.lumora.data.PlaylistRepository.DEFAULT_USER_AGENT
                announce(missing.map { ep -> lumora.downloads.enqueueResult(xtreamEpisodeItem(ep, ua)) }, noSource = 0)
            }
            return
        }
        class Next(val videoId: String, val key: String, val label: String, val subtitle: String, val still: String?)
        val first = missing.first()
        val rest = missing.drop(1).mapNotNull { ep ->
            val id = stremioVideoIds[ep.id]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Next(id, episodeUrl(ep), episodeLabel(ep), ep.title, ep.image)
        }
        // Episodes the addons' meta gave no id: no source can be asked for them.
        val noId = missing.size - 1 - rest.size
        val firstLabel = episodeLabel(first)
        val firstKey = episodeUrl(first)
        val firstVideoId = stremioVideoIds[first.id].orEmpty()
        downloadPicker(firstLabel, Stremio.TYPE_SERIES, firstVideoId, firstLabel, first.title, firstKey, still = first.image) { picked ->
            val firstResult = lumora.downloads.enqueueResult(
                DownloadItem.of(picked, firstLabel, first.title, ch.logo, firstKey, ch.playlistId, ch.id, still = first.image),
            )
            if (rest.isEmpty()) return@downloadPicker announce(listOf(firstResult), noSource = noId)
            // At once, while the others' sources are looked for (that can take a minute).
            val start = DownloadFaceRules.seasonStart(firstResult)
            val more = lumora.resources.getQuantityString(R.plurals.w6p_season_finding, rest.size, rest.size)
            post(lumora.getString(R.string.w6p_notice_join, lumora.getString(start.text), more), view = start.view)
            val addons = lumora.stremioFor(ch.playlistId)
            lumora.appScope.launch {
                val results = arrayListOf(firstResult)
                var none = noId
                for (n in rest) {
                    val s = try {
                        addons.autoPick(Stremio.TYPE_SERIES, n.videoId, hint = picked)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.w("Lumora", "season download: no pick for ${n.key}", e)
                        null
                    }
                    if (s == null || !s.playable) {
                        none++
                        continue
                    }
                    results += withContext(Dispatchers.Main) {
                        lumora.downloads.enqueueResult(DownloadItem.of(s, n.label, n.subtitle, ch.logo, n.key, ch.playlistId, ch.id, still = n.still))
                    }
                }
                PerfLog.log("season download: ${rest.size + 1} asked, ${results.count(DownloadFaceRules::queued)} queued, $none without a source")
                withContext(Dispatchers.Main) { announce(results, none) }
            }
        }
    }

    /** A season download's word ([downloadSeason]): its text, and View (Downloads, at [showUrl]'s episodes). */
    private class SeasonNotice(val text: String, val view: Boolean, val showUrl: String)

    /** A season download's last word that came while the player was up: said when this page is back. */
    private var heldSeasonNotice: SeasonNotice? = null

    private fun sayHere(n: SeasonNotice) {
        if (n.view) snack(n.text, getString(R.string.view)) { startActivity(DownloadsActivity.intent(this, n.showUrl)) }
        else snack(n.text)
    }

    /**
     * The film's Download ([DownloadFaceRules.tap]): start one; while it runs, Downloads; once
     * here, play / delete it. Failed: another source when only that fixes it (the pick replaces
     * the failed one), else it goes back in the queue ("Downloading again"), else Downloads at it.
     */
    private fun onMovieDownloadTapped() {
        val d = movieDownload
        val st = stremio
        when (DownloadFaceRules.tap(d, canPick = st != null)) {
            DownloadFaceRules.Tap.MENU -> if (d != null) ui.showMenu(MENU_DOWNLOAD, listOf(
                getString(R.string.play_downloaded) to { playDownloaded(d) },
                getString(R.string.delete_download) to {
                    app.downloads.delete(d.id)
                    snack(R.string.download_deleted)
                },
            ))
            DownloadFaceRules.Tap.OPEN_DOWNLOADS -> startActivity(DownloadsActivity.intent(this))
            DownloadFaceRules.Tap.OPEN_AT_ITEM -> if (d != null) {
                startActivity(DownloadsActivity.intent(this).putExtra(EXTRA_ITEM_ID, d.id))
            }
            DownloadFaceRules.Tap.RETRY -> if (d != null) {
                ensureNotificationPermission()
                app.downloads.resume(d.id)
                say(DownloadFaceRules.notice(EnqueueResult.RETRIED))
            }
            DownloadFaceRules.Tap.START, DownloadFaceRules.Tap.NEW_SOURCE -> {
                val name = Titles.clean(channel.name)
                if (st != null) downloadPicker(name, st.first, st.second, name, null, channel.url)
                else if (client != null) downloadXtream(channel.url, name, channel.groupTitle, channel.url)
            }
        }
    }

    /** The downloaded film plays as the film (its key, this profile), Stremio or IPTV ([playDownloadedEpisode]). */
    private fun playDownloaded(d: DownloadItem) {
        val uri = app.downloads.fileUri(d) ?: return snack(R.string.download_missing, long = true)
        val item = PlayerActivity.QueueItem(channel.name, d.subtitle.orEmpty(), d.key, channel.logo, channel.id)
        startActivity(PlayerActivity.queueIntent(this, channel.playlistId, listOf(item), 0, mapOf(d.key to localSource(d, uri))))
    }

    /** The film's Download action follows its download (this profile's). */
    private fun followMovieDownload() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.downloads.stateFor(channel.playlistId, channel.url).collect(::showMovieDownload)
            }
        }
    }

    /** [d] (this profile's film download, or null) on the action ([DownloadFaceRules.face]). */
    private fun showMovieDownload(d: DownloadItem?) {
        movieDownload = d
        val f = DownloadFaceRules.face(d)
        val label = getString(f.label)
        ui.download = DownloadFace(
            state = f.state,
            progress = f.progress,
            queued = f.queued,
            label = label,
            description = if (f.reason && d != null) getString(R.string.w6p_download_failed_desc, DownloadText.reason(this, d)) else label,
            // Its whole percent from the bytes, as the shell's pill says it (none without a total).
            short = if (f.state == DownloadFaceRules.ON_ITS_WAY && d != null && d.total > 0) {
                getString(R.string.w6p_download_percent, (d.done.coerceIn(0, d.total) * 100 / d.total).toInt())
            } else "",
        )
    }

    /** The episode rows and the season's Download follow their downloads (at most ~4 times a second). */
    private fun followEpisodeDownloads() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.downloads.itemsFor(channel.playlistId)
                    .map { EpisodeRows.byKey(it) }
                    .distinctUntilChanged()
                    .conflate()
                    .collect { now ->
                        episodeDownloads = now
                        ui.downloads = now
                        updateSeasonDownload()
                        delay(DOWNLOAD_REBIND_MS)
                    }
            }
        }
    }

    /** The series' Download, for the selected season: a ring while any of it downloads, a tick once all is here. */
    private fun updateSeasonDownload() {
        if (!::channel.isInitialized || channel.kind != Kind.SERIES) return
        val season = seasonNumbers.getOrNull(selectedSeason) ?: 1
        val st = EpisodeRows.season(seasonAired().map(::episodeUrl), episodeDownloads)
        val percent = (st.fraction * 100).toInt()
        val description = when {
            st.allDone -> if (season == 0) getString(R.string.r2d_specials_downloaded) else getString(R.string.r2d_season_downloaded, season)
            st.inFlight > 0 -> if (season == 0) getString(R.string.r2d_downloading_specials, percent) else getString(R.string.r2d_downloading_season, season, percent)
            else -> if (season == 0) getString(R.string.r2d_download_specials) else getString(R.string.r2d_download_season, season)
        }
        ui.download = DownloadFace(
            state = when {
                st.allDone -> 2
                st.inFlight > 0 -> 1
                else -> 0
            },
            progress = st.fraction,
            label = if (season == 0) getString(R.string.r2d_download_specials) else getString(R.string.download_season_short, season),
            description = description,
        )
    }

    // ── Details & cast ──

    private fun showCast(members: List<com.fahadali.lumora.data.stremio.CastMember>, names: List<String>) {
        ui.cast = members.filter { it.name.isNotBlank() }.take(CAST_WITH_PHOTOS_MAX).ifEmpty {
            names.map(String::trim).filter { it.isNotEmpty() }.distinct().take(CAST_NAMES_MAX)
                .map { com.fahadali.lumora.data.stremio.CastMember(it, null, null) }
        }
    }

    /** The crew line: "Director  Denis Villeneuve", opening the person sheet when the addons can search. */
    private fun showCrew(directors: List<String>) {
        val names = directors.map(String::trim).filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }
        ui.crew = if (names.isEmpty()) null else FactRow(
            resources.getQuantityString(R.plurals.cine_title_directors, names.size),
            names.joinToString(", "),
            if (ui.peopleTappable) names else emptyList(),
            PersonRole.DIRECTOR,
        )
    }

    private fun showFacts(rows: List<TitleFacts.Row>) {
        ui.facts = rows.map { r ->
            val writers = r.label == TitleFacts.Label.WRITERS || r.label == TitleFacts.Label.CREATORS
            val people = if (writers && ui.peopleTappable) r.people else emptyList()
            FactRow(factLabel(r), r.value, people, if (people.isNotEmpty()) PersonRole.WRITER else null)
        }
    }

    private fun factLabel(r: TitleFacts.Row): String = when (r.label) {
        TitleFacts.Label.RELEASED -> getString(R.string.about_released)
        TitleFacts.Label.STATUS -> getString(R.string.about_status)
        TitleFacts.Label.COUNTRY -> getString(R.string.about_country)
        TitleFacts.Label.AWARDS -> getString(R.string.about_awards)
        TitleFacts.Label.WRITERS -> resources.getQuantityString(R.plurals.cine_title_writers, r.people.size.coerceAtLeast(1))
        TitleFacts.Label.CREATORS -> resources.getQuantityString(R.plurals.cine_title_creators, r.people.size.coerceAtLeast(1))
        TitleFacts.Label.VIDEO -> getString(R.string.about_video)
    }

    /** A people row: one name opens its sheet; several ask which first, at the row. */
    override fun onFact(row: FactRow, anchor: String) {
        val role = row.role ?: return
        if (row.people.isEmpty()) return
        if (row.people.size == 1) onPerson(row.people[0], role, null)
        else ui.showMenu(anchor, row.people.map { n -> n to { onPerson(n, role, null) } })
    }

    override fun onPerson(name: String, role: PersonRole, photo: String?) {
        if (!::channel.isInitialized || !ui.peopleTappable) return
        PersonSheet.show(this, channel.playlistId, name, role, photo, channel.url)
    }

    /**
     * The genres: a chip opens Discover on its genre when an installed catalog of [type] lists it (in
     * that catalog's spelling); the others are plain. IPTV: plain.
     */
    private fun showGenreChips(genres: List<String>, type: String?) {
        val names = EpisodeRows.pillGenres(genres)
        val sources = if (type == null || names.isEmpty()) emptyList() else try {
            app.stremioFor(channel.playlistId).discoverSources(type)
        } catch (e: Exception) {
            emptyList()
        }
        val options = sources.map { src -> src.extraDefs.firstOrNull { it.name == "genre" }?.options.orEmpty() }
        ui.genres = names.map { g ->
            val listing = if (type == null) null else EpisodeRows.genreListing(g, options)
            if (listing == null || type == null) GenreChip(g, null)
            else {
                val src = sources[listing.first]
                GenreChip(g) {
                    startActivity(com.fahadali.lumora.ui.browse.DiscoverActivity.intent(
                        this, channel.playlistId, type, src.addon.base, src.catalog.id, listing.second,
                    ))
                }
            }
        }
    }

    /** Two or more trailers: their row (P21); one is the Trailer action alone. YouTube's titles come after. */
    private fun bindTrailers(trailers: List<String>) {
        val ids = trailers.map(String::trim).filter { it.isNotEmpty() }.distinct()
        if (ids.size < MIN_TRAILERS) {
            trailerTitlesJob?.cancel()
            ui.trailers = emptyList()
            return
        }
        if (ids == ui.trailers) return
        ids.forEach { id -> TrailerTitles.known(id)?.let { ui.trailerTitles[id] = it } }
        ui.trailers = ids
        val missing = ids.filter { TrailerTitles.known(it) == null }
        if (missing.isEmpty()) return
        trailerTitlesJob?.cancel()
        trailerTitlesJob = lifecycleScope.launch {
            delay(TRAILER_TITLES_DELAY_MS)
            for (id in missing) launch {
                val title = TrailerTitles.fetch(app.http, id) ?: return@launch
                ui.trailerTitles[id] = title
            }
        }
    }

    // ── More like this, More from ──

    /** More like this, once per page: the profile's addons for a Stremio title, the category for IPTV. */
    private fun startRelated() {
        startMoreFrom()
        startSeries()
        if (relatedStarted || DetailsSection.MORE !in sections) return
        val ch = channel
        val loader: suspend (Boolean) -> List<RelatedSection.Pick>?
        if (stremio != null) {
            val meta = stremioMeta ?: return relatedPageFailed()
            loader = { retry: Boolean -> RelatedSection.stremioPicks(app, ch.playlistId, meta, retry) }
        } else {
            loader = { _: Boolean -> RelatedSection.groupPicks(app, ch) }
        }
        relatedStarted = true
        relatedLoader = loader
        askRelated(retry = false)
    }

    private fun relatedPageFailed() {
        if (relatedStarted) return
        ui.related = RelatedView.Failed(retry = false)
    }

    override fun onRelatedRetry() {
        if (ui.related !is RelatedView.Failed || relatedLoader == null) return
        askRelated(retry = true)
    }

    private fun askRelated(retry: Boolean) {
        val loader = relatedLoader ?: return
        relatedJob?.cancel()
        ui.related = RelatedView.Loading
        relatedJob = lifecycleScope.launch {
            val picks = try {
                loader(retry)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "related titles failed", e)
                null
            }
            when {
                picks == null -> ui.related = RelatedView.Failed(retry = true)
                picks.size < RelatedSection.MIN_ITEMS -> ui.related = RelatedView.Empty
                else -> {
                    val tiles = picks.map { p ->
                        val fav = try {
                            repo.isFavorite(p.row.playlistId, p.row.url)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            false
                        }
                        PosterTile(p.row, p.subtitle?.takeIf(String::isNotBlank), p.preview, fav)
                    }
                    ui.related = RelatedView.Shown(tiles)
                    followRelatedStars(tiles.map { it.row })
                }
            }
        }
    }

    /** My List marks on More like this follow changes (a long-press here, the title's own page). */
    private fun followRelatedStars(rows: List<ChannelEntity>) {
        relatedStars?.cancel()
        if (rows.isEmpty()) return
        relatedStars = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(rows.map { r -> repo.observeIsFavorite(r.playlistId, r.url).map { r.url to it } }) { it.toMap() }
                    .collect { stars ->
                        val now = ui.related as? RelatedView.Shown ?: return@collect
                        val next = now.tiles.map { t -> stars[t.row.url]?.takeIf { it != t.favorite }?.let { t.copy(favorite = it) } ?: t }
                        if (next != now.tiles) ui.related = RelatedView.Shown(next)
                    }
            }
        }
    }

    /**
     * "More from <director>" (P18): a Stremio film with one director whose addons can search; asked
     * once the page has settled, shown with three or more titles, at the end of Details & cast.
     */
    private var seriesAsked = false

    /** The films of this film's series, once the page is up: they lead More like this. Little to ask, so on mobile data too. */
    private fun startSeries() {
        if (seriesAsked || stremio == null || channel.kind != Kind.MOVIE) return
        val meta = stremioMeta ?: return
        val imdb = (meta.preview.imdbId ?: meta.preview.id).takeIf { it.startsWith("tt") } ?: return
        seriesAsked = true
        lifecycleScope.launch {
            delay(SERIES_DELAY_MS)
            val films = app.filmSeries.of(imdb, online = true)
            if (films.size < 2) return@launch
            val pid = channel.playlistId
            ui.seriesParts = tilesOf(pid, films.filter { it.id != imdb }, emptySet()).map { t ->
                t.copy(favorite = try { repo.isFavorite(pid, t.row.url) } catch (e: CancellationException) { throw e } catch (_: Exception) { false })
            }
            ui.filmSeries = MoreFrom(getString(R.string.series_in_order), tilesOf(pid, films, emptySet()).mapIndexed { i, t ->
                val here = films[i].id == imdb
                t.copy(subtitle = "${i + 1} · " + if (here) getString(R.string.series_this_film) else films[i].releaseInfo.orEmpty())
            }, at = (films.indexOfFirst { it.id == imdb } - 1).coerceAtLeast(0))
            refreshSections()
        }
    }

    private fun startMoreFrom() {
        if (moreFromAsked || stremio == null || channel.kind != Kind.MOVIE || !ui.peopleTappable) return
        val director = stremioMeta?.director?.map(String::trim)?.filter { it.isNotEmpty() }?.distinct()?.singleOrNull() ?: return
        moreFromAsked = true
        val pid = channel.playlistId
        lifecycleScope.launch {
            delay(MORE_FROM_DELAY_MS)
            val name = PersonRows.clean(director)
            if (name.isEmpty()) return@launch
            val found = try {
                app.stremioFor(pid).titlesWith(name, channel.url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora-MoreFrom", "titles with $name failed", e)
                null
            }
            val items = found?.let(PersonRows::moreFrom).orEmpty()
            if (items.size < MORE_FROM_MIN) return@launch
            ui.moreFrom = MoreFrom(getString(R.string.r2t_more_from, name), tilesOf(pid, items, emptySet()))
            refreshSections()
            moreFromFollow?.cancel()
            moreFromFollow = launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    PersonRows.myListUrls(repo, pid)
                        .catch { e -> android.util.Log.w("Lumora-MoreFrom", "My List follow failed", e) }
                        .collect { urls ->
                            val m = ui.moreFrom ?: return@collect
                            ui.moreFrom = m.copy(tiles = m.tiles.map { it.copy(favorite = it.row.url in urls) })
                        }
                }
            }
        }
    }

    private fun tilesOf(pid: Long, items: List<MetaPreview>, myList: Set<String>): List<PosterTile> =
        items.mapIndexed { i, m ->
            val row = m.toTransientRow(pid, i)
            PosterTile(row, RelatedSection.line(m), m, row.url in myList)
        }

    /** A poster tap: the quick look over More like this (a Stremio title), else the title's page. */
    override fun onPoster(t: PosterTile, quickLook: Boolean) {
        // The series' row has this very film in it.
        if (::channel.isInitialized && t.row.url == channel.url) return
        val preview = t.preview
        if (quickLook && preview != null && ::channel.isInitialized) QuickLookSheet.show(this, channel.playlistId, preview, null)
        else Navigator.open(this, t.row)
    }

    /** A poster's long-press: play (a film), watched, its page, My List. */
    override fun onPosterLong(t: PosterTile, anchor: String) {
        val ch = t.row
        val ticks = app.watchedFor(ch.playlistId)
        val seen = ticks.isWatched(ch.url)
        val actions = buildList<Pair<String, () -> Unit>> {
            if (ch.kind == Kind.MOVIE) {
                add(getString(R.string.play) to { Navigator.playTitle(this@DetailsActivity, ch) })
                add(getString(if (seen) R.string.mark_unwatched else R.string.mark_watched) to {
                    ticks.set(ch.url, !seen)
                    snack(if (seen) R.string.mark_unwatched_done else R.string.mark_watched_done)
                })
            }
            add(getString(R.string.action_details) to { Navigator.open(this@DetailsActivity, ch) })
            add(getString(if (t.favorite) R.string.r1_lib_remove_my_list else R.string.r1_lib_add_my_list) to {
                val was = t.favorite
                app.appScope.launch { runCatching { repo.setFavorite(ch.playlistId, ch.url, !was, ch) } }
                snack(getString(if (was) R.string.r1_lib_removed_my_list else R.string.r1_lib_added_my_list), getString(R.string.undo)) {
                    app.appScope.launch { runCatching { repo.setFavorite(ch.playlistId, ch.url, was, ch) } }
                }
            })
        }
        ui.showMenu(anchor, actions)
    }

    override fun posterWatched(t: PosterTile): Boolean = app.watchedFor(t.row.playlistId).isWatched(t.row.url)

    // ── Restore ──

    /** A restored position, once the sections and the first rows are in. */
    private fun maybeApplyScroll() {
        if (sections.isEmpty()) return
        if (onEpisodes && ui.episodes.isEmpty() && currentEpisodes().isNotEmpty()) return
        val restore = restoreScroll ?: return
        restoreScroll = null
        // Once the list has laid the new content out (the next frame).
        composeView.post {
            composeView.post {
                lifecycleScope.launch { ui.list.scrollToItem(restore.first, restore.second) }
            }
        }
    }

    // ── Small things ──

    override fun onBack() = onBackPressedDispatcher.onBackPressed()

    override fun finish() {
        super.finish()
        // W4-MOTION: the spring exit below API 34 (onCreate's overrideActivityTransition above it).
        @Suppress("DEPRECATION")
        if (android.os.Build.VERSION.SDK_INT < 34) overridePendingTransition(R.anim.lumora_page_return, R.anim.lumora_page_close)
    }

    private fun readSpoilerSetting() {
        ui.hideSpoilers = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).getBoolean(KEY_HIDE_SPOILERS, false)
    }

    private fun splitNames(s: String?): List<String> = s.orEmpty().split(',', '/', ';').map { it.trim() }.filter { it.isNotEmpty() }

    private fun splitGenres(s: String?): List<String> = EpisodeRows.pillGenres(s.orEmpty().split(',', '/', ';', '|'), Int.MAX_VALUE)

    private fun appLocale(): Locale = resources.configuration.locales[0] ?: Locale.getDefault()

    // ── Test hooks (the screen renders) ──

    @VisibleForTesting
    internal fun scrollPageBy(px: Float) {
        lifecycleScope.launch { ui.list.scrollBy(px) }
    }

    /** The list's state, for a render's log. */
    @VisibleForTesting
    internal fun debugState(): String {
        val l = ui.list
        return "first=${l.firstVisibleItemIndex}/${l.firstVisibleItemScrollOffset} pinned=${ui.debugPinned} pinnedPx=${ui.pinnedPx} items=" +
            l.layoutInfo.visibleItemsInfo.joinToString { "${it.index}:${it.key.toString().take(12)}@${it.offset}" }
    }

    @VisibleForTesting
    internal fun showSectionAt(index: Int) {
        sections.getOrNull(index)?.let { onSection(it) }
    }

    @VisibleForTesting
    internal fun pickSeasonAt(index: Int) = pickSeason(index, user = true)

    /** The film's Download action as [d] makes it (the same face the store's flow gives it). */
    @VisibleForTesting
    internal fun debugMovieDownload(d: DownloadItem?) = showMovieDownload(d)

    /** The Download action's face as it is now (a render's check). */
    @VisibleForTesting
    internal fun debugDownloadFace(): DownloadFace = ui.download

    companion object {
        private const val EXTRA_CHANNEL_ID = "channel_id"
        private const val EXTRA_SEASON = "details_season"
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val EXTRA_URL = "fallback_url"
        private const val EXTRA_SERIES_NAME = "fallback_series"
        private const val EXTRA_NAME = "fallback_name"
        private const val EXTRA_POSTER = "fallback_poster"

        private const val STATE_EXPANDED = "expanded_plots"
        private const val STATE_SEASON = "season"
        private const val STATE_SECTION = "section"
        private const val STATE_LIST_INDEX = "list_index"
        private const val STATE_LIST_OFFSET = "list_offset"
        private const val STATE_PLOT = "plot_expanded"

        internal const val MENU_PLAY = "play"
        internal const val MENU_DOWNLOAD = "download"
        internal const val MENU_SEASON = "season:"
        internal fun episodeMenuKey(ep: Episode) = "ep:${ep.season}:${ep.number}"
        internal fun episodeDownloadMenuKey(ep: Episode) = "epdl:${ep.season}:${ep.number}"

        private const val DOWNLOAD_REBIND_MS = 250L
        private const val POSTER_ART_WAIT_MS = 400L
        private const val MORE_FROM_DELAY_MS = 1100L
        private const val SERIES_DELAY_MS = 300L
        private const val MORE_FROM_MIN = 3
        private const val MIN_TRAILERS = 2
        private const val TRAILER_TITLES_DELAY_MS = 600L
        private const val KEY_HIDE_SPOILERS = "hide_spoilers"
        private const val NEW_EPISODE_MS = 7L * 24 * 60 * 60 * 1000
        private const val NEXT_EPISODE_MS = 14L * 24 * 60 * 60 * 1000
        private const val NEW_SEASON_MS = 30L * 24 * 60 * 60 * 1000
        private const val CAST_WITH_PHOTOS_MAX = 24
        private const val CAST_NAMES_MAX = 12
        /** The backdrop at most this wide (the poster wash is decoded tiny: LumoraSoftArt). */
        private const val BACKDROP_MAX_PX = 1600
        /** What a logo sits on: the art under the hero's scrim. */
        private const val SCRIM_LUMINANCE = 0.03
        /** A logo darker than this against the scrim gets a soft light behind it (red on black reads). */
        private const val HALO_CONTRAST = 2.0
        private const val TEXT_WAIT_MS = 700L
        private const val LATE_SWAP_MS = 350L

        fun intent(context: Context, channelId: Long) =
            Intent(context, DetailsActivity::class.java).putExtra(EXTRA_CHANNEL_ID, channelId)

        /** Any title, including Stremio search results that have no row in the database. */
        fun intent(context: Context, ch: ChannelEntity) =
            intent(context, ch.id)
                .putExtra(EXTRA_PLAYLIST_ID, ch.playlistId)
                .putExtra(EXTRA_URL, ch.url)
                .putExtra(EXTRA_NAME, ch.name)
                .putExtra(EXTRA_POSTER, ch.logo)

        /** From a resume point: also what finds the row again (the film's URL, or the series' name). */
        fun intent(context: Context, p: WatchProgressEntity) =
            intent(context, p.detailsChannelId ?: -1)
                .putExtra(EXTRA_PLAYLIST_ID, p.playlistId.takeIf { it > 0 } ?: -1)
                .putExtra(EXTRA_URL, p.url)
                .putExtra(EXTRA_SERIES_NAME, p.subtitle?.substringBefore(" · ")?.trim())

        private fun formatTime(ms: Long): String {
            val s = ms / 1000
            return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
        }
    }
}

/**
 * The breathing field's window: the whole screen behind the page. The field is 112% of it, centred
 * (6% overscan a side, so its drift never shows an edge); this clips it.
 */
internal class FieldHost(context: Context) : FrameLayout(context) {
    init {
        clipChildren = true
        background = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec((w * OVERSCAN).roundToInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((h * OVERSCAN).roundToInt(), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val x = (w - c.measuredWidth) / 2
            val y = (h - c.measuredHeight) / 2
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }

    private companion object {
        const val OVERSCAN = 1.12f
    }
}
