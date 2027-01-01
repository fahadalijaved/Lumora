package com.fahadali.lumora.tv.player

import com.fahadali.lumora.tv.TvFonts
import com.fahadali.lumora.tv.fadesWhole
import coil3.load
import com.fahadali.lumora.player.*


import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.databinding.ActivityTvPlayerBinding
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.fahadali.lumora.data.xtream.XtreamClient
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.tv.TvMapRules.Spot
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.stremio.key
import com.fahadali.lumora.data.stremio.sameAs
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.SkipSegments
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.data.stremio.StremioRepository
import com.fahadali.lumora.data.stremio.StreamInfo
import com.fahadali.lumora.data.stremio.SourcePrefs
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.TvDetailsActivity
import com.fahadali.lumora.tv.TvSourcesRules
import com.fahadali.lumora.tv.TV_BOLD
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class TvPlayerActivity : AppCompatActivity(), GestureLayer.Listener, com.fahadali.lumora.ui.common.FocusRing.Exempt {

    private lateinit var binding: ActivityTvPlayerBinding
    private lateinit var player: ExoPlayer
    private lateinit var sources: StreamSourceFactory
    private val repo by lazy { app.repository }
    private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val handler = Handler(Looper.getMainLooper())

    private var playlistId = -1L
    private var playlistUserAgent: String? = null
    private var channels: List<ChannelEntity> = emptyList()
    private var index = 0
    private val current: ChannelEntity? get() = channels.getOrNull(index)

    /** A movie or a season's episodes; prev / next walk the queue. */
    data class QueueItem(
        val title: String,
        val subtitle: String,
        val url: String,
        val poster: String? = null,
        /** Movie / series row to reopen from "Continue watching". */
        val detailsChannelId: Long? = null,
    )

    private var queueItems: List<QueueItem> = emptyList()
    /** The queue is in a random order ("Any episode"): what follows is by chance, never the show's Up next. */
    private var shuffled = false
    /** False from (re)starting playback until a picture is on screen. */
    private var firstFrameShown = false

    /** Stremio titles: the stream chosen (or auto-picked) per title key, and the one now playing. */
    private val pickedStreams = HashMap<String, StreamItem>()
    private var lastStream: StreamItem? = null
    /** Switching source mid-film: carry on from here. */
    private var pendingSeekMs: Long? = null
    private val evenSound by lazy { com.fahadali.lumora.player.EvenSound(this) }
    private lateinit var sound: com.fahadali.lumora.player.EvenSound.Output
    /**
     * Where this item's stream was started (its resume point), how long the title ran last time,
     * and the error clips skipped in a row for a title: what [playingErrorClip] works with.
     */
    private var startedAtMs: Long? = null
    private var expectedRun: Pair<String, Long>? = null
    private var clipSkips: Pair<String, Int>? = null
    /** This title's last source sent an error clip: the next pick says so. */
    private var clipFor: String? = null
    /** Where the start being found now will begin (Choose source on the cover keeps it). */
    private var startingAt: Long? = null
    /** What's actually playing (for Stremio titles: the resolved stream, not the title key). */
    private var resolved: ChannelEntity? = null
    private val isStremio get() = current?.url?.startsWith("stremio:") == true
    /** This queue's Stremio profile (its addons, sign-in, remembered sources). */
    private val stremioRepo get() = app.stremioFor(playlistId)
    private val settings by lazy { app.settings }
    private var sleepAt: Long? = null
    private val sleepRunnable = Runnable {
        player.pause()
        sleepAt = null
        // Nobody has touched the remote for a long while: a doze (the phone's rule). The episodes
        // that played to their end untouched are unwatched again.
        if (com.fahadali.lumora.player.BedtimeController.dozed(lastKeyAt, System.currentTimeMillis())) rememberDoze()
        finish()
    }

    private var queueMode = false
    private var xtream: XtreamClient? = null
    private var epgJob: Job? = null

    private var retries = 0
    private var triedHlsFallback = false
    private var resizeModeIndex = 0
    private var volumeLevel = 0f
    private var seekPreviewMs: Long? = null
    private var userSeeking = false

    private val hideControls = Runnable {
        setControlsVisible(false)
        if (!player.playWhenReady) handler.postDelayed({ if (!controlsShown) showPause() }, 400)
    }
    private val hideIndicator = Runnable {
        binding.indicator.isVisible = false
        binding.levelPill.animate().alpha(0f).setDuration(180).withEndAction { binding.levelPill.isVisible = false; binding.levelPill.alpha = 1f }.start()
    }
    private val hideBanner = Runnable { binding.banner.isVisible = false }
    private val progressTick = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TvFonts.init(this)
        binding = ActivityTvPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enterImmersive()

        sources = StreamSourceFactory(this, app.http)
        val bufferMs = settings.bufferSeconds * 1000
        // Even sound sits in the audio sink: voices up, or a calmer night (the phone's EvenSound).
        // Dolby for the TV's own speakers is decoded here: the clock of the TV's own decoding put every film out of step.
        sound = evenSound.output { SpeakerSound.wrap(this, it) }
        // What is listened with, and the sound delay kept for it, from the first film on.
        evenSound.start()
        val renderers = sound.renderersFactory.setEnableDecoderFallback(true)
            // FFmpeg after the device's own decoders: only used for audio the phone can't play
            // (DTS / TrueHD / some AC3 tracks played silent before).
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        if (settings.preferSoftwareDecoding) {
            // Try software decoders first: fixes green/garbled video on some IPTV streams.
            renderers.setMediaCodecSelector { mime, secure, tunneling ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                    .sortedBy { it.hardwareAccelerated }
            }
        }
        player = ExoPlayer.Builder(this)
            .setRenderersFactory(ownLook.renderers(renderers))
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs((bufferMs / 2).coerceAtLeast(2_500), bufferMs.coerceAtLeast(5_000), 1_500, 3_000)
                    // The film's first seconds stay: WarmSound goes back to them, and without this asked the source for them again.
                    .setBackBuffer(2_000, true)
                    .build()
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(playerListener)
        player.addListener(tallyClock)
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioTrackInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
                rawSound = !androidx.media3.common.util.Util.isEncodingLinearPcm(audioTrackConfig.encoding)
                android.util.Log.i("Lumora", "sound out: " + if (rawSound) "raw (${audioTrackConfig.encoding}), decoded by the device" else "decoded here")
            }
        })
        setPlayIcon(player.playWhenReady)
        // Your languages (Settings: audio_language, subtitle_language, subtitles_on). The subtitles
        // used to follow the AUDIO language. A pick made in the player this session wins from the
        // next item on (the Audio & subtitles panel sets the preferred language + role there).
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(settings.audioLanguage)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !settings.subtitlesOn)
            .setPreferredTextLanguage(settings.subtitleLanguage)
            .build()
        // The saved default (e.g. 4:3) suits the near-square unfolded screen; the folded phone is wide,
        // so it always starts in Fit there.
        resizeModeIndex = if (resources.configuration.smallestScreenWidthDp >= 600) settings.defaultAspect.coerceIn(0, AspectMode.entries.lastIndex)
        else AspectMode.FIT.ordinal
        AspectMode.follow(binding.playerView) { AspectMode.from(resizeModeIndex) }
        binding.root.post { applyAspect() }
        binding.playerView.player = player
        boostLevel = settings.prefs.getInt(KEY_BOOST, 0).coerceIn(0, BOOST_STEPS.lastIndex)
        if (boostLevel > 0) applyBoost()
        liftSubtitlesOutOfVideo()
        binding.playerView.findViewById<android.view.ViewGroup>(androidx.media3.ui.R.id.exo_content_frame)?.let { ownLook.attach(player, it) }
        binding.gestureLayer.listener = this
        subtitles // apply the saved subtitle look

        setupControls()
        setupScrims()
        setupCover()
        setupParts()
        drawer = TvChannelDrawer(binding.root as android.widget.FrameLayout, nowPlaying) { i ->
            // The one-pane list (pasted links): a pick plays it, the controls don't come back.
            panelFrom = null
            if (pickingSound) soundPicked(channels.getOrNull(i)) else jumpTo(i)
        }
        // The two-pane list (R3-10, T49): a pick from another group swaps the zapping list.
        drawer.onPickFrom = { list, i, group, favoritesOnly ->
            if (pickingSound) {
                panelFrom = null
                soundPicked(list.getOrNull(i))
            } else pickFromDrawer(list, i, group, favoritesOnly)
        }
        drawer.onToggleFavorite = { ch ->
            // The list has flipped its heart already: that is the new state.
            val on = drawer.isFavourite(ch)
            if (ch.url == current?.url) {
                favouriteOn = on
                updateActions()
            }
            lifecycleScope.launch { repo.setFavorite(owner(ch), ch.url, on, ch) }
        }
        // BACK, newest first (OnBackPressedDispatcher): the parts' and panels' own callbacks while
        // they are open (Episodes, Audio & subtitles, the live Sources list, the two-pane channel
        // list, "Are you still watching?", the post-film card) are asked before this one. Back always
        // closes the topmost thing only, and never reaches onKeyDown's rules.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    sheet.isOpen -> sheet.close()
                    drawerOpen() -> drawer.close()
                    // A channel number being typed: dropped.
                    typedNumber.isNotEmpty() -> cancelNumber()
                    // Moving the scrub marker: dropped, no seek.
                    scrubber.cancel() -> syncParts()
                    // Up: Back puts them away first, like every TV player (it left the film).
                    controlsShown -> setControlsVisible(false)
                    // The next-episode card (the controls hidden): dismissed; the episode then ends
                    // as the autoplay setting says.
                    nextCard.isShown -> nextCard.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
                    // Live TV's info bar: put away.
                    infoBar.isShown -> infoBar.hide()
                    // A programme played from the provider's recording: back to the channel it was opened from.
                    liveReturn != null -> backToLive()
                    // The pause screen, the loading cover and the error card: Back leaves.
                    else -> finish()
                }
            }
        })
        watchWhatIsUnder()
        load(intent)
        com.fahadali.lumora.tv.TvReminders.follow(this, free = { !focusOverlayOpen() && !isInPip() }) { ch ->
            onNewIntent(intent(this, ch.playlistId, ch.id, Kind.LIVE, null, false))
        }
    }

    private lateinit var drawer: TvChannelDrawer
    private fun drawerOpen() = ::drawer.isInitialized && drawer.isOpen
    private val nowPlaying by lazy {
        com.fahadali.lumora.ui.common.NowPlaying(lifecycleScope, app.epg, { playlistId }) {
            if (::drawer.isInitialized) drawer.refresh()
        }
    }

    // ── R3-11: R3-09's parts and R3-10's panels, wired ─────────────────────────────

    private val root: android.widget.FrameLayout get() = binding.root as android.widget.FrameLayout

    /** What R3-09's parts ask about the playing item (read on the main thread, when needed). */
    private val probe = object : TvPlaybackProbe {
        override val positionMs: Long get() = placeNow()
        override val durationMs: Long get() = player.duration.let { if (it == C.TIME_UNSET || it <= 0) -1L else it }
        override val bufferedMs: Long get() = player.bufferedPosition
        override val isPlaying: Boolean get() = player.isPlaying
        override val isLive: Boolean get() = this@TvPlayerActivity.isLive()
        override val currentUrl: String? get() = current?.url
        override val overlayOpen: Boolean get() = overlayUp()
    }

    /** Left / Right with the controls hidden (T40): a marker moves, one seek after the keys. */
    private lateinit var scrubber: TvScrubber
    /** Skip intro / recap / credits (T51). */
    private lateinit var skipPill: TvSkipPill
    /** The next episode in the credits, with its countdown (T41). */
    private lateinit var nextCard: TvNextCard
    /** Live TV's now / next bar (T49): on every zap, Right and INFO. */
    private lateinit var infoBar: TvLiveInfoBar
    /** Made when first opened (each goes on top of what is there by then). */
    private var episodesPanel: TvEpisodesPanel? = null
    private var tracksPanel: TvTracksPanel? = null
    private var stillCard: TvStillWatching? = null
    private var postCard: TvPostPlayCard? = null

    private fun episodes(): TvEpisodesPanel = episodesPanel ?: TvEpisodesPanel(this, root).also { episodesPanel = it }
    private fun tracks(): TvTracksPanel = tracksPanel ?: TvTracksPanel(this, root).also { p ->
        tracksPanel = p
        p.onLift = { px -> subtitles.liftForDock(px) }
        p.onSample = { on -> subtitles.aside(on) }
    }
    private fun still(): TvStillWatching = stillCard ?: TvStillWatching(this, root).also { stillCard = it }
    private fun post(): TvPostPlayCard = postCard ?: TvPostPlayCard(this, root).also { postCard = it }
    private fun stillShown() = stillCard?.isShown == true
    private fun postShown() = postCard?.isShown == true
    private fun partsReady() = ::nextCard.isInitialized

    /** A panel, the drawer, a sheet or a card that holds the remote is up (keys and focus are its own). */
    private fun focusOverlayOpen(): Boolean = guideOpen || lastChannels != null || sheet.isOpen || drawerOpen() || episodesPanel?.isOpen == true ||
        tracksPanel?.isOpen == true || stillShown() || postShown()

    /** TvPlaybackProbe.overlayOpen: one of those, or the loading cover or the error card. */
    private fun overlayUp(): Boolean = coverFor != null || binding.error.isVisible || focusOverlayOpen()

    /** The pill a panel was opened from: the controls come back on it when the panel closes. */
    private var panelFrom: TvPlayerActions.Action? = null
    /** The channel list is open and has no close callback of its own: looked at after every key. */
    private var drawerWatch = false
    private val drawerCheck = Runnable {
        if (drawerWatch && !drawerOpen()) {
            drawerWatch = false
            afterPanel()
        }
    }

    /** The skip segments (SkipSegments) of [segmentsFor], loaded once after READY. */
    private var segments: List<SkipSegments.Segment> = emptyList()
    private var segmentsFor: String? = null
    private var segmentsJob: Job? = null
    /** Skipped already: its pill doesn't come back for it. */
    private var skippedSegment: SkipSegments.Segment? = null

    /** The item whose parts (cards, segments, picks) are set up. */
    private var partsFor: String? = null
    /** Back on the next card: not offered again for this item. */
    private var nextDismissedFor: String? = null
    /** The card's OK (not its countdown) asked for the next one. */
    private var nextByKey = false
    /** The next Stremio episode's source, looked for while the card shows (T41). */
    private var preload: kotlinx.coroutines.Deferred<StreamItem?>? = null
    private var preloadFor: String? = null

    /** "Are you still watching?" (T52): the last key (any key, a session command), and the autoplays since. */
    private var lastKeyAt = System.currentTimeMillis()
    private var autoplaysUntouched = 0
    /** Episodes that ended with nobody touching the remote: unwatched again after a doze (the phone's rule). */
    private val endedUntouched = LinkedHashSet<String>()
    /** Saves still running (a doze's untick lands after them). Main thread only. */
    private val inFlightSaves = ArrayList<Job>()
    /** Stopped by itself with nobody there: saves keep the place as left (no tick, no Up next). */
    private var dozing = false
    /** The item whose start is held (the question is up): only an answer starts it (CLAUDE.md's holds). */
    private var holdFor: String? = null

    /** "Because you watched" (T56): [postPicks] for [postPicksFor], loaded once after READY. */
    private var postPicks: List<TvPostPlayCard.Pick> = emptyList()
    private var postPicksFor: String? = null
    private var postJob: Job? = null
    private var postDismissedFor: String? = null
    /** The film ended on the card: it stays a while (longer with every key), then the player closes. */
    private var postHolding = false
    private val postPlayDone = Runnable { if (!isFinishing) finish() }

    /** Live TV: the playing channel is a favourite (null: not known yet). */
    private var favouriteOn: Boolean? = null
    /** The channel watched before this one ("Back to …", the remote's LAST key). */
    private var lastChannel: ChannelEntity? = null
    /** The group the zapping list is (the channel list opens on it; a pick from another group changes it). */
    private var zapGroup: String? = null
    private var zapFavourites = false
    /** What's on now / next on [guideFor] (the guide, else Xtream's short EPG). */
    private var guideFor: String? = null
    private var guideNow: ProgrammeEntity? = null
    private var guideNext: ProgrammeEntity? = null
    /** The info bar waits (briefly) for this channel's guide before it shows. */
    private var infoWanted: String? = null
    /** The channel the info bar last came up for by itself (a retry of it doesn't bring it again). */
    private var infoShownFor: String? = null
    private val infoFallback = Runnable {
        val ch = current ?: return@Runnable
        if (infoWanted == ch.url) {
            infoWanted = null
            showInfoBarNow(ch)
        }
    }

    /** A channel number being typed ("12", T53). */
    private var typedNumber = ""
    private val numberCommit = Runnable { commitNumber() }

    /** The TV's media controls and Google Assistant (T53). */
    private var session: TvMediaSession? = null
    private var sessionTried = false

    /** The header's logo is for this art key; the badges' words now. */
    private var headerLogoFor: String? = null
    private var headerJob: Job? = null
    private var badgesKey: String? = null

    /** The addons' subtitles the Audio & subtitles panel lists (by url). */
    private var addonSubList: List<com.fahadali.lumora.data.stremio.SubtitleItem> = emptyList()
    private var tracksJob: Job? = null
    /** The pill the Audio & subtitles panel was opened from (null: the MENU key). */
    private var tracksFrom: TvPlayerActions.Action? = null
    /** A panel handing on to the menu sheet (Subtitle style): the pill the sheet gives focus back to. */
    private var sheetHandOff: TvPlayerActions.Action? = null
    /** The menu sheet brings the controls back when it closes (opened from them), and onto which pill. */
    private var sheetWithControls = false
    private var sheetFocus: TvPlayerActions.Action? = null
    /** The Audio & subtitles panel's rows: the track each key stands for. */
    private val trackKeys = HashMap<String, Pair<Tracks.Group, Int>>()
    /** The live Sources list's jobs (the search and each addon asked again): stopped when it closes. */
    private val sourcesJobs = ArrayList<Job>()

    private fun setupParts() {
        // Each part adds its view on top of what is there: these go under the channel list, the
        // sheet, the panels and the cards, which are made later.
        scrubber = TvScrubber(root, probe) { ms ->
            if (liveScrub.active) endScrub(ms) else player.seekTo(ms)
            handler.post {
                updateProgress()
                syncParts()
            }
        }
        // With the controls up the marker is drawn on the seek bar itself.
        scrubber.onDrop = { endScrub(null) }
        scrubber.onChange = { to ->
            if (to != null && canScrubLive()) liveScrub.to(to)
            if (controlsShown) updateProgress()
            syncParts()
        }
        skipPill = TvSkipPill(root)
        nextCard = TvNextCard(root).also { it.onRoom = { px -> subtitles.liftForCard(px) } }
        infoBar = TvLiveInfoBar(root)
        // The number being typed: an opaque pill (no gradient, no shadow).
        binding.channelNumber.background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::sheet).apply { cornerRadius = dp(18).toFloat() }
    }

    /** Once a second while the player is on screen: the cards and the pill follow the position. */
    private val partsTick: Runnable = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 1000)
            if (drawerWatch && !drawerOpen()) {
                drawerWatch = false
                afterPanel()
            }
            syncParts()
            updateNextCard()
            updatePostCard()
            updateSkipPill()
        }
    }

    /**
     * The cards step aside while anything is over the player, the marker is moving or a number is
     * being typed, and come back after; the next card's countdown waits while the video doesn't play.
     * Called on every open / close and once a second.
     */
    private fun syncParts() {
        if (!partsReady()) return
        val focusUp = focusOverlayOpen()
        val over = focusUp || coverFor != null || binding.error.isVisible || scrubber.isActive || typedNumber.isNotEmpty()
        nextCard.setPaused(over)
        nextCard.setCountdownHeld(!player.isPlaying)
        if (over || nextCard.isShown) skipPill.hide()
        if ((focusUp || binding.error.isVisible) && infoBar.isShown) infoBar.hide()
    }

    /** How far the cards rise while the controls are up: clear of the bottom row. */
    private fun controlsLiftPx(): Int {
        val h = binding.bottomArea.height.takeIf { it > 0 } ?: dp(170)
        // The cards sit 48dp up; with the controls they sit 16dp over the bottom area.
        return (h - dp(48) + dp(16)).coerceAtLeast(0)
    }

    /** A new item: its cards, segments and picks start over (a retry or another source of it keeps them). */
    private fun resetItemParts(channel: ChannelEntity) {
        if (partsFor == channel.url) return
        partsFor = channel.url
        if (partsReady()) {
            nextCard.hide()
            skipPill.hide()
            scrubber.cancel()
        }
        postCard?.hide()
        handler.removeCallbacks(postPlayDone)
        postHolding = false
        postDismissedFor = null
        nextDismissedFor = null
        segmentsJob?.cancel()
        segments = emptyList()
        segmentsFor = null
        skippedSegment = null
        postJob?.cancel()
        postPicks = emptyList()
        postPicksFor = null
        badgesKey = null
        binding.headerBadges.removeAllViews()
        binding.headerBadges.isVisible = false
        favouriteOn = null
        // A hold is only ever for its own item.
        if (holdFor != null && holdFor != channel.url) holdFor = null
        // The next one's source search: kept only when this is the one it was for.
        if (preloadFor != null && preloadFor != channel.url) {
            preload?.cancel()
            preload = null
            preloadFor = null
        }
    }

    /** Someone is there: a key, or a command from the TV's media controls or the Assistant. */
    private fun noteKey() {
        lastKeyAt = System.currentTimeMillis()
        autoplaysUntouched = 0
        endedUntouched.clear()
        // Awake after all: saves are normal again.
        if (!isFinishing) dozing = false
    }

    /**
     * A panel (Episodes, Audio & subtitles) or the channel list closed: the cards come back, and the
     * controls with focus on the pill that opened it ([panelFrom]); opened by a key with the controls
     * hidden, the video stays as it was. Posted: never from inside a focus callback.
     */
    private fun afterPanel() {
        val from = panelFrom
        panelFrom = null
        handler.post {
            if (isFinishing) return@post
            syncParts()
            if (focusOverlayOpen()) return@post
            when {
                binding.error.isVisible -> focusError()
                coverFor != null -> cover.focus()
                from != null -> {
                    setControlsVisible(true)
                    (pillView(from) ?: binding.btnPlayPause).requestFocus()
                }
            }
        }
    }

    /** A card that held the remote went (Still watching, the post-film card): focus back on what is up underneath. */
    private fun refocusUnderneath() {
        handler.post {
            if (isFinishing || focusOverlayOpen()) return@post
            syncParts()
            when {
                binding.error.isVisible -> focusError()
                coverFor != null -> cover.focus()
            }
        }
    }

    /** [ch]'s own stream is on screen (not the loading cover, not another item's, not an addon's error clip). */
    private fun mineOnScreen(ch: ChannelEntity): Boolean =
        sourceSetFor == ch.url && firstFrameShown && coverFor == null && !binding.error.isVisible && !playingErrorClip()

    /** This item's segments, fitted to the stream playing (times past its end are another cut's). */
    private fun segmentsHere(): List<SkipSegments.Segment> =
        if (segmentsFor == current?.url) SkipSegments.fit(com.fahadali.lumora.player.ChapterSkips.over(segments, chapterSkips()), player.duration.coerceAtLeast(0)) else emptyList()

    /** The file's own ([com.fahadali.lumora.player.ChapterSkips]), worked out once per film: asked for on every tick. */
    private fun chapterSkips(): List<SkipSegments.Segment> {
        val dur = player.duration
        if (chapters.isEmpty() || dur <= 0) return emptyList()
        ownSkips?.takeIf { it.first === chapters && it.second == dur }?.let { return it.third }
        val movie = current?.url?.let { Stremio.parseKey(it)?.first } == Stremio.TYPE_MOVIE
        return com.fahadali.lumora.player.ChapterSkips.of(chapters, dur, movie).also { ownSkips = Triple(chapters, dur, it) }
    }

    private var ownSkips: Triple<List<com.fahadali.lumora.player.Chapter>, Long, List<SkipSegments.Segment>>? = null

    /** Where the credits start in a file of [durationMs], when SkipSegments knows (and believes) it. */
    private fun creditsStart(durationMs: Long): Long? =
        if (durationMs <= 0 || durationMs == C.TIME_UNSET) null else TvPlayerRules.creditsStartAt(segmentsHere(), durationMs)

    /**
     * After READY, once per item, off the main thread: where its intro, recap and credits are. A
     * Stremio episode by its video id, a film by its id; IPTV has none.
     */
    private fun loadSegments() {
        val ch = current ?: return
        if (segmentsFor == ch.url || ch.kind == Kind.LIVE || sourceSetFor != ch.url) return
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        val movie = type == Stremio.TYPE_MOVIE
        if (!movie && !TvPlayerActions.isStremioEpisode(ch.url)) return
        segmentsFor = ch.url
        segments = emptyList()
        skippedSegment = null
        val length = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        segmentsJob?.cancel()
        segmentsJob = lifecycleScope.launch {
            val t = PerfLog.now()
            val found = try {
                if (movie) app.skips.forTitle(id, length, movie = true) else app.skips.forEpisode(id, length)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (segmentsFor != ch.url) return@launch
            segments = found
            PerfLog.log("tv player: ${found.size} skip segments for ${ch.url} +${PerfLog.now() - t}ms")
        }
    }

    /**
     * Skip intro / recap / credits, from the once-a-second tick: shown while a segment plays (never
     * over a panel, the cover, the marker or the next card; credits belong to the next card when an
     * episode follows, and to the post-film card when it has picks), gone after it.
     */
    private fun updateSkipPill() {
        if (!partsReady()) return
        val ch = current
        val seg = if (ch == null || segmentsFor != ch.url || !mineOnScreen(ch) || isLive() || overlayUp() ||
            scrubber.isActive || nextCard.isOffered || postShown() || typedNumber.isNotEmpty() || isInPip()
        ) null else {
            val queued = (queueMode && index < channels.lastIndex) || postPicks.isNotEmpty()
            TvPlayerRules.skipSegmentAt(TvPlayerRules.skippable(segmentsHere(), queued), placeNow())
                ?.takeIf { it != skippedSegment }
        }
        val label = seg?.let { TvSkipPill.labelFor(this, it.type) }
        if (seg == null || label == null) {
            skipPill.hide()
            return
        }
        // By itself, when that is on and it was reached from its start (not moved into). Credits stay: something may follow them.
        if (settings.prefs.getBoolean(KEY_SKIP_AUTO, false) && seg.type != SkipSegments.Type.CREDITS && placeNow() < seg.startMs + AUTO_SKIP_WINDOW_MS) {
            skippedSegment = seg
            player.seekTo(seg.endMs)
            showBanner(getString(if (seg.type == SkipSegments.Type.RECAP) R.string.recap_skipped else R.string.intro_skipped))
            skipPill.hide()
            return
        }
        skipPill.show(label) {
            skippedSegment = seg
            player.seekTo(seg.endMs)
            handler.post { updateProgress() }
        }
    }

    /**
     * The next-episode card (T41), from the once-a-second tick: offered from
     * TvPlayerRules.nextOfferAt (the credits' start when known), with the next one's still, "S1 E4 ·
     * Title" and "Next season" at a finale; its countdown plays it by itself (autoplay on). Seeking
     * back before that, another item or a hold takes it away. While it shows, the next Stremio
     * episode's source is looked for.
     */
    private fun updateNextCard() {
        if (!partsReady()) return
        val ch = current
        val hasNext = queueMode && index < channels.lastIndex
        val dur = player.duration
        val pos = placeNow()
        val credits = if (hasNext) creditsStart(dur) else null
        val offerAt = if (hasNext && dur > 0 && dur != C.TIME_UNSET) TvPlayerRules.nextOfferAt(dur, credits) else Long.MAX_VALUE
        val due = ch != null && hasNext && mineOnScreen(ch) && !isLive() && pos >= offerAt &&
            nextDismissedFor != ch.url && holdFor == null && !isInPip() && player.playbackState != Player.STATE_ENDED
        if (!due) {
            if (nextCard.isOffered) nextCard.hide()
            return
        }
        val playing = ch!!
        val first = !nextCard.isOffered
        val countdown = TvPlayerActions.nextCountdownMs(settings.autoplayNext, credits != null, dur - pos, player.playbackParameters.speed)
        nextCard.show(nextCardFor(index + 1), countdown,
            onPlay = {
                val byKey = nextByKey
                nextByKey = false
                if (current === playing) rollOn(auto = !byKey)
            },
            onDismiss = {
                // The episode ends as the autoplay setting says.
                nextDismissedFor = playing.url
                nextByKey = false
            },
        )
        if (first) {
            preloadNext()
            PerfLog.log("tv player: next card at ${TvPlayerRules.clock(pos)} (${if (credits != null) "credits" else "guessed"}), countdown ${countdown}ms")
        }
    }

    /** The card's words for queue item [i]: "S1 E4 · Title" (or its name), "Next episode" / "Next season", its still. */
    private fun nextCardFor(i: Int): TvNextCard.Next {
        val c = channels[i]
        val item = queueItems.getOrNull(i)?.takeIf { it.url == c.url }
        val title = item?.title ?: c.name
        val sub = item?.subtitle ?: c.groupTitle
        val name = PlayerRules.episodeTitle(title)
        val nums = PlayerRules.episodeNumbers(c.url, title, sub)
        val line = when {
            nums == null -> Titles.clean(title)
            nums.first != null -> TvNextCard.titleFor(this, nums.first!!, nums.second, name).toString()
            else -> episodeCode(null, nums.second, name)
        }
        val now = seasonAt(index)
        val then = seasonAt(i)
        val label = TvNextCard.labelFor(this, TvPlayerActions.opensNextSeason(now, then)).toString()
        return TvNextCard.Next(line, label, item?.poster ?: c.logo)
    }

    /** Queue item [i]'s season (its Stremio id, else its "Show · Season 2" line); null: not known. */
    private fun seasonAt(i: Int): Int? {
        val c = channels.getOrNull(i) ?: return null
        val item = queueItems.getOrNull(i)?.takeIf { it.url == c.url }
        val sub = item?.subtitle ?: c.groupTitle
        return PlayerRules.episodeNumbers(c.url, item?.title ?: c.name, sub)?.first ?: episodeParts(sub)?.second
    }

    /** [ch] is an episode of a show (a Stremio episode key, or queued under "Show · Season N"). */
    private fun isEpisode(ch: ChannelEntity): Boolean {
        if (TvPlayerActions.isStremioEpisode(ch.url)) return true
        val item = queueItems.getOrNull(channels.indexOf(ch))?.takeIf { it.url == ch.url }
        return queueMode && episodeParts(item?.subtitle ?: ch.groupTitle) != null
    }

    /**
     * The next Stremio episode's source, looked for while its card shows: it is often ready by the
     * time the card's countdown ends ([awaitPreload] takes it). Cancelled when the user goes
     * elsewhere ([resetItemParts]).
     */
    private fun preloadNext() {
        val next = channels.getOrNull(index + 1) ?: return
        if (!queueMode || pickedStreams[next.url] != null || preloadFor == next.url) return
        val (type, id) = Stremio.parseKey(next.url) ?: return
        preload?.cancel()
        preloadFor = next.url
        val hint = lastStream ?: stremioRepo.recall(current?.url ?: "")
        val dead = deadSources.toSet()
        val t = PerfLog.now()
        preload = lifecycleScope.async {
            try {
                stremioRepo.autoPick(type, id, hint, exclude = dead).also {
                    PerfLog.log("tv player: next episode's source ${if (it != null) "found" else "not found"} early +${PerfLog.now() - t}ms")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    /** [ch]'s source looked for early (the next card): waited for, then taken as its pick. */
    private suspend fun awaitPreload(ch: ChannelEntity) {
        val job = preload?.takeIf { preloadFor == ch.url } ?: return
        preload = null
        preloadFor = null
        if (job.isCancelled) return
        val s = try {
            job.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            // This start was cancelled (rethrown); the search alone was: nothing found early.
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            null
        }
        if (s != null && s.playable && s.key() !in deadSources && pickedStreams[ch.url] == null) pickedStreams[ch.url] = s
    }

    /**
     * The next episode now: the card's OK ([auto] false), its countdown at the credits or autoplay at
     * the end ([auto]: nobody pressed anything, so it counts towards "Are you still watching?"). The
     * one ending is saved as finished (ticked, Up next). When the question is due, the next one starts
     * HELD (playWhenReady false) under the card: only an answer starts it (CLAUDE.md's holds rule).
     */
    private fun rollOn(auto: Boolean) {
        val ch = current ?: return
        if (!queueMode || index >= channels.lastIndex) return
        if (partsReady()) nextCard.hide()
        val nextUrl = channels[index + 1].url
        var ask = false
        if (auto) {
            autoplaysUntouched++
            endedUntouched += ch.url
            ask = settings.askStillWatching && !isInPip() &&
                TvPlayerRules.askStillWatching(autoplaysUntouched, System.currentTimeMillis() - lastKeyAt)
        }
        if (ask) holdFor = nextUrl
        zap(1, finished = true)
        if (ask && current?.url == nextUrl) showStillWatching()
    }

    /**
     * A doze (stopped by itself with nobody there: "Are you still watching?" unanswered, the sleep
     * timer, the end of the queue after a long while untouched): the episodes that played to their end
     * untouched are unwatched again, after every save still running (the phone's rule, R1-03), and the
     * saves from here keep the place as left.
     */
    private fun rememberDoze() {
        dozing = true
        if (endedUntouched.isEmpty() || playlistId < 0) return
        val untick = endedUntouched.toList()
        endedUntouched.clear()
        val store = app.watchedFor(playlistId)
        val running = inFlightSaves.filter { it.isActive }
        if (running.isEmpty()) store.setAll(untick, false)
        else app.appScope.launch {
            running.joinAll()
            store.setAll(untick, false)
        }
        PerfLog.log("tv player: doze, ${untick.size} episodes unwatched again")
    }

    /** "Are you still watching?" over the held next episode: Continue, Back to details, Stop. */
    private fun showStillWatching() {
        val ch = current ?: return
        if (holdFor != ch.url) return
        // Nothing else over it, nothing in its way.
        if (sheet.isOpen) sheet.close()
        if (drawerOpen()) drawer.close()
        episodesPanel?.close()
        tracksPanel?.close()
        setControlsVisible(false)
        hidePause()
        if (partsReady()) {
            nextCard.hide()
            skipPill.hide()
            infoBar.hide()
        }
        val heading = currentHeading()
        val title = heading?.let { getString(R.string.tv_r3pp_dot_join, Titles.clean(it.show), episodeCode(it.season, it.episode, it.title)) }
            ?: Titles.clean(queueItems.getOrNull(index)?.title ?: ch.name)
        val details = detailsIntent() != null
        still().show(
            title,
            onContinue = { stillContinue() },
            onDetails = if (details) ({ finishToDetails() }) else null,
            onStop = { stillStop() },
        )
        syncParts()
        PerfLog.log("tv player: still watching? after $autoplaysUntouched autoplays, ${(System.currentTimeMillis() - lastKeyAt) / 60_000} min without a key")
    }

    /** Continue: the held episode starts (the answer is the user's own action). */
    private fun stillContinue() {
        val ch = current ?: return
        val held = holdFor == ch.url
        holdFor = null
        autoplaysUntouched = 0
        refocusUnderneath()
        // Its stream is in already: it starts now. Not yet: it starts when it is (playWhenReady follows the hold).
        if (held && sourceSetFor == ch.url && (coverFor == null || coverMedia)) {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.playWhenReady = true
        }
    }

    /** Stop, Back on the card, or its ten minutes ran out with no key (asleep: a doze). */
    private fun stillStop() {
        if (System.currentTimeMillis() - lastKeyAt >= TvPlayerRules.STILL_GIVE_UP_MS - 1_000L) rememberDoze()
        finish()
    }

    /**
     * The title page for what is playing (an episode: its show; Stremio keys find it from the key,
     * R1-07); null for a live channel or something with no page (a pasted link).
     */
    private fun detailsIntent(): Intent? {
        val ch = current ?: return null
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        val stremio = Stremio.parseKey(ch.url)
        val row = item?.detailsChannelId
        if (stremio == null && row == null) return null
        if (stremio != null && stremio.first != Stremio.TYPE_MOVIE && stremio.first != Stremio.TYPE_SERIES) return null
        val p = WatchProgressEntity(
            url = ch.url, positionMs = 0, durationMs = 0,
            playlistId = playlistId.takeIf { it >= 0 },
            title = item?.title ?: ch.name, subtitle = item?.subtitle ?: ch.groupTitle,
            poster = item?.poster ?: ch.logo, detailsChannelId = row,
        )
        return TvDetailsActivity.intent(this, p)
    }

    /**
     * Back to details: the title page is under the player when it was started from there (closing
     * the player shows it); from anywhere else it is opened first.
     */
    private fun finishToDetails() {
        if (!underIsDetails) detailsIntent()?.let { i ->
            try {
                startActivity(i)
            } catch (e: android.content.ActivityNotFoundException) {
                // Nothing to show it with: the player just closes.
            }
        }
        finish()
    }

    /** The screen that was under the player when it came up was a title page. */
    private var underIsDetails = false
    private var underWatch: android.app.Application.ActivityLifecycleCallbacks? = null

    /**
     * Which screen is under the player: the one that stops right after the player has come up (an
     * opaque screen over it stops it). Watched once, from onCreate; let go at once after.
     */
    private fun watchWhatIsUnder() {
        val cb = object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityStopped(activity: android.app.Activity) {
                if (activity === this@TvPlayerActivity) return
                underIsDetails = activity is TvDetailsActivity
                stopWatchingUnder()
            }
            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: android.app.Activity) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        }
        underWatch = cb
        application.registerActivityLifecycleCallbacks(cb)
    }

    private fun stopWatchingUnder() {
        underWatch?.let { application.unregisterActivityLifecycleCallbacks(it) }
        underWatch = null
    }

    /**
     * "Because you watched" picks (T56) for a Stremio film with nothing queued after it: loaded once
     * after READY (the title's meta, then TvPostPlayCard.picksFor), never on the start's path.
     */
    private fun loadPostPicks() {
        val ch = current ?: return
        if (postPicksFor == ch.url) return
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        if (type != Stremio.TYPE_MOVIE || (queueMode && index < channels.lastIndex)) return
        postPicksFor = ch.url
        postPicks = emptyList()
        postJob?.cancel()
        val pid = playlistId
        postJob = lifecycleScope.launch {
            val meta = try {
                stremioRepo.meta(type, id, saved = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return@launch
            val picks = TvPostPlayCard.picksFor(app, pid, meta)
            if (postPicksFor == ch.url) postPicks = picks
        }
    }

    /**
     * The post-film card, from the once-a-second tick: up in the credits (TvPlayerRules.nextOfferAt)
     * when there are picks and nothing else is up (the controls, a panel, the marker); taken away
     * again when the film is sought back before them.
     */
    private fun updatePostCard() {
        val ch = current ?: return
        val picksHere = postPicks.isNotEmpty() && postPicksFor == ch.url && postDismissedFor != ch.url
        val dur = player.duration
        val offerAt = if (dur > 0 && dur != C.TIME_UNSET) TvPlayerRules.nextOfferAt(dur, creditsStart(dur)) else Long.MAX_VALUE
        val inCredits = player.playbackState == Player.STATE_ENDED || placeNow() >= offerAt
        if (postShown()) {
            if ((!picksHere || !inCredits) && !postHolding) {
                postCard?.hide()
                refocusUnderneath()
            }
            return
        }
        if (!picksHere || !inCredits || !mineOnScreen(ch) || controlsShown || focusOverlayOpen() ||
            (partsReady() && scrubber.isActive) || typedNumber.isNotEmpty() || isInPip()
        ) return
        showPostCard()
    }

    private fun showPostCard() {
        val ch = current ?: return
        hidePause()
        if (partsReady()) skipPill.hide()
        val title = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }?.title ?: ch.name
        val taste = com.fahadali.lumora.data.taste.TasteStore.of(this)
        val rateKey = com.fahadali.lumora.data.stremio.Related.titleKey(ch.url)
        val owner = playlistId
        post().show(
            TvPostPlayCard.heading(this, title), postPicks,
            onOpen = { pick ->
                PerfLog.log("tv player: post-play pick ${pick.ch.url}")
                val opened = try {
                    startActivity(TvDetailsActivity.intent(this, pick.ch))
                    true
                } catch (e: android.content.ActivityNotFoundException) {
                    false
                }
                if (opened) finish()
            },
            onBack = { finishToDetails() },
            onDismiss = {
                postDismissedFor = ch.url
                // Over the film's end: nothing left to watch.
                if (postHolding || player.playbackState == Player.STATE_ENDED) finish() else refocusUnderneath()
            },
            rated = rateKey?.let { taste.rating(owner, it) },
            onRate = { r -> rateKey?.let { taste.rate(owner, it, r); app.trackers.rated(owner, it, r) } },
        )
        syncParts()
    }

    /**
     * The film ended: with picks (and nothing else up) the card stays a while, then the player
     * closes; every key keeps it longer. False: nothing to hold, close as before.
     */
    private fun holdOnPostCard(): Boolean {
        val ch = current ?: return false
        if (postPicks.isEmpty() || postPicksFor != ch.url || postDismissedFor == ch.url) return false
        if (!postShown()) {
            if (focusOverlayOpen()) return false
            setControlsVisible(false)
            showPostCard()
        }
        if (!postShown()) return false
        postHolding = true
        handler.removeCallbacks(postPlayDone)
        handler.postDelayed(postPlayDone, POST_PLAY_HOLD_MS)
        return true
    }

    // ── The header (T50, T55): logo or name, the line, the badges ──

    /** "S1 E3 · Pilot" ("E5 · Title" without a season; the code alone without a name). */
    private fun episodeCode(season: Int?, number: Int, title: String?): String {
        val code = if (season != null) getString(R.string.tv_r3pp_episode_code, season, number) else getString(R.string.tv_r3pp_episode_e, number)
        val t = title?.trim()
        return if (t.isNullOrEmpty()) code else getString(R.string.tv_r3pp_dot_join, code, t)
    }

    /** An item queued as "3. Pilot" under "Show · Season 1" (or a Stremio episode key): its show and numbers. */
    private fun headingOf(url: String, title: String?, subtitle: String?, name: String): PlayerRules.EpisodeHeading? {
        val episode = TvPlayerActions.isStremioEpisode(url) || (queueMode && episodeParts(subtitle) != null)
        return PlayerRules.episodeHeading(url, episode, title, subtitle, name)
    }

    /** The playing item's heading (null: a film, a channel). */
    private fun currentHeading(): PlayerRules.EpisodeHeading? {
        val ch = current ?: return null
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        return headingOf(ch.url, item?.title ?: ch.name, item?.subtitle ?: ch.groupTitle, ch.name)
    }

    /** A live channel (a list to zap), not a film, an episode or a replay. */
    private fun liveChannel(): Boolean = current?.kind == Kind.LIVE && !queueMode

    /**
     * The header for what is playing: the show's / film's logo (else its name), the line under it
     * (TvPlayerActions.headerLine: the episode, a Stremio film's source playing, live: what's on),
     * and the badges once its own stream is in. Called on every start, source pick and guide answer.
     */
    /** What is on, by its name (for a paired phone: TvFromPhone). */
    @Volatile internal var nowShown: String = ""
        private set

    private fun updateHeader() {
        val ch = current ?: return
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        val sub = item?.subtitle ?: ch.groupTitle
        val live = liveChannel()
        val heading = currentHeading()
        val title = when {
            heading != null -> Titles.clean(heading.show)
            live -> ch.name
            else -> Titles.clean(item?.title ?: ch.name)
        }
        binding.title.text = title
        nowShown = title
        binding.headerLogo.contentDescription = title
        val onNow = guideNow?.takeIf { guideFor == ch.url }?.let { p ->
            getString(R.string.tv_r3pp_dot_join, p.title, getString(R.string.tv_r3pnl_until, clockFormat.format(java.util.Date(p.endMs))))
        }
        val stremioFilm = Stremio.parseKey(ch.url)?.first == Stremio.TYPE_MOVIE
        // The source playing now (the queue's line went stale after a switch, and old rows saved one).
        val stream = pickedStreams[ch.url] ?: lastStream?.takeIf { sourceSetFor == ch.url }
        val line = TvPlayerActions.headerLine(
            live = live,
            episodeLine = heading?.let { episodeCode(it.season, it.episode, it.title) },
            stremioFilm = stremioFilm,
            sourceLabel = stream?.let(SourcePrefs::label),
            subtitle = sub,
            onNow = onNow,
        )
        binding.subtitle.text = line.orEmpty()
        binding.subtitle.isVisible = !line.isNullOrBlank()
        alignBadges()
        loadHeaderLogo(ch)
    }

    /** The badges follow the line with a gap, or start the line when there is none. */
    private fun alignBadges() {
        val first = binding.headerBadges.getChildAt(0) ?: return
        val lp = first.layoutParams as? android.view.ViewGroup.MarginLayoutParams ?: return
        val gap = if (binding.subtitle.isVisible) dp(14) else 0
        if (lp.marginStart != gap) {
            lp.marginStart = gap
            first.layoutParams = lp
        }
    }

    /** The title's logo in the header (bounded by ArtPrefetch.logoRequest); channels keep their name. */
    private fun loadHeaderLogo(ch: ChannelEntity) {
        val key = if (liveChannel()) null else artKeyOf(ch)
        if (key == headerLogoFor && key != null) return
        headerLogoFor = key
        headerJob?.cancel()
        binding.headerLogo.setImageDrawable(null)
        binding.headerLogo.isVisible = false
        binding.title.isVisible = true
        if (key == null) return
        headerJob = lifecycleScope.launch {
            val t = PerfLog.now()
            val url = cover.logoUrl?.takeIf { cover.artKey == key } ?: run {
                val mc = metaChannel()
                mc?.let { com.fahadali.lumora.tv.TvMeta.cached(it)?.logo }
                    ?: mc?.url?.let { TitleArt.logo(it) }
                    ?: mc?.let { com.fahadali.lumora.tv.TvMeta.of(this@TvPlayerActivity, it)?.logo }
            } ?: return@launch
            val bmp = ArtPrefetch.awaitLogo(this@TvPlayerActivity, url) ?: return@launch
            if (headerLogoFor != key) return@launch
            binding.headerLogo.setImageBitmap(bmp)
            binding.headerLogo.isVisible = true
            binding.title.isVisible = false
            PerfLog.log("tv player header: logo for $key +${PerfLog.now() - t}ms")
        }
    }

    /** The format chosen now for [type] (before the renderer has one of its own). */
    private fun selectedFormat(type: Int): androidx.media3.common.Format? = player.currentTracks.groups
        .filter { it.type == type && it.isSelected }
        .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let(g::getTrackFormat) }

    /**
     * The header's badges from what is decoding (the phone's P61 rules, PlayerRules.streamBadges):
     * "4K", "HDR10" / "DV" / "HLG", "5.1", "Atmos". None for live TV, nor before this item's own
     * stream is on screen. Rebuilt only when the words change.
     */
    private fun refreshBadges() {
        val ch = current
        val mine = ch != null && firstFrameShown && sourceSetFor == ch.url && (coverFor == null || coverMedia)
        val words = if (!mine || ch == null) emptyList() else {
            val live = liveChannel() || player.isCurrentMediaItemLive
            val v = player.videoFormat ?: selectedFormat(C.TRACK_TYPE_VIDEO)
            val a = selectedFormat(C.TRACK_TYPE_AUDIO) ?: player.audioFormat
            PlayerRules.streamBadges(
                live,
                v?.let { f ->
                    PlayerRules.VideoFacts(
                        f.width, f.height, f.sampleMimeType, f.codecs,
                        f.colorInfo?.colorTransfer ?: -1, f.colorInfo?.hdrStaticInfo != null,
                    )
                },
                a?.let { f -> PlayerRules.AudioFacts(f.channelCount, f.sampleMimeType, f.codecs) },
                null,
            )
        }
        val key = words.joinToString("|")
        if (key == badgesKey) return
        badgesKey = key
        val row = binding.headerBadges
        row.removeAllViews()
        words.forEachIndexed { i, w ->
            row.addView(badge(w), android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(if (i == 0) 14 else 8) })
        }
        alignBadges()
        row.isVisible = words.isNotEmpty()
        row.contentDescription = if (words.isEmpty()) null else getString(R.string.tv_r3pl_badges_desc, words.joinToString(", "))
    }

    /** A small outlined chip ("4K"): white text, a soft white outline, no fill. */
    private fun badge(text: String) = android.widget.TextView(this).apply {
        this.text = text
        textSize = 14f
        typeface = TV_BOLD
        setTextColor(TvColors.TEXT)
        includeFontPadding = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setPadding(dp(8), dp(4), dp(8), dp(4))
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(6).toFloat()
            setStroke(maxOf(1, (1.5f * resources.displayMetrics.density).toInt()), 0x8CFFFFFF.toInt())
        }
    }

    /** Resolution, frame rate, codecs, bitrate and buffer of what's playing right now. */
    /** HDR10 / HDR10+ / HLG / Dolby Vision, from the playing format (null = SDR / unknown). */
    private fun hdrLabel(): String? {
        val f = player.videoFormat ?: return null
        if (f.sampleMimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION) return "Dolby Vision"
        return when (f.colorInfo?.colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> if (f.colorInfo?.hdrStaticInfo != null) "HDR10" else "HDR10 (PQ)"
            C.COLOR_TRANSFER_HLG -> "HLG"
            else -> null
        }
    }

    /**
     * HDR video: ask for the HDR colour mode so the panel can use its extra headroom (otherwise
     * some phones show HDR dim, like SDR squeezed into HDR). Back to normal for SDR.
     */
    private fun applyHdrMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val hdr = hdrLabel() != null
        val mode = if (hdr) android.content.pm.ActivityInfo.COLOR_MODE_HDR else android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT
        if (window.colorMode != mode) window.colorMode = mode
    }

    private fun showStreamInfo(back: (() -> Unit)? = null) {
        val v = player.videoFormat
        val a = player.audioFormat
        fun kbps(b: Int) = if (b > 0) "${b / 1000} kbps" else null
        val lines = listOfNotNull(
            v?.let { f ->
                listOfNotNull(
                    if (f.width > 0) "${f.width}×${f.height}" else null,
                    f.frameRate.takeIf { it > 0 }?.let { "%.2f fps".format(java.util.Locale.US, it).replace(".00", "") },
                    f.codecs ?: f.sampleMimeType?.substringAfter('/'),
                    hdrLabel() ?: "SDR",
                    kbps(f.bitrate),
                ).joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { getString(R.string.info_video, it) }
            },
            a?.let { f ->
                listOfNotNull(
                    f.codecs ?: f.sampleMimeType?.substringAfter('/'),
                    when {
                        f.channelCount > 2 -> "${f.channelCount - 1}.1"
                        f.channelCount == 2 -> "Stereo"
                        f.channelCount == 1 -> "Mono"
                        else -> null
                    },
                    f.sampleRate.takeIf { it > 0 }?.let { "${it / 1000.0} kHz".replace(".0 ", " ") },
                    kbps(f.bitrate),
                ).joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { getString(R.string.info_audio, it) }
            },
            getString(R.string.info_buffer, ((player.bufferedPosition - placeNow()) / 1000).coerceAtLeast(0)),
            (resolved ?: current)?.url?.substringBefore('?')?.substringAfterLast('.')?.takeIf { it.length in 2..4 }?.uppercase()?.let { getString(R.string.info_format, it) },
        )
        sheet.message(getString(R.string.stream_info), lines.joinToString("\n"), back = back)
    }

    /** Hand the stream to VLC / MX Player / Just Player etc. (with title and user agent). */
    // ── Chromecast ──
    private var castListener: com.google.android.gms.cast.framework.SessionManagerListener<com.google.android.gms.cast.framework.CastSession>? = null

    private val mediaRouter by lazy { androidx.mediarouter.media.MediaRouter.getInstance(this) }
    private val routeCallback = object : androidx.mediarouter.media.MediaRouter.Callback() {}

    /** TVs Lumora can cast to right now (found by the passive scan the player runs while open). */
    private fun castRoutes(cast: com.google.android.gms.cast.framework.CastContext): List<androidx.mediarouter.media.MediaRouter.RouteInfo> {
        val selector = cast.mergedSelector ?: return emptyList()
        return mediaRouter.routes.filter { !it.isDefaultOrBluetooth && it.isEnabled && it.matchesSelector(selector) }
    }

    private fun scanForTvs(active: Boolean) {
        val selector = com.fahadali.lumora.player.cast.Casting.context(this)?.mergedSelector ?: return
        mediaRouter.removeCallback(routeCallback)
        mediaRouter.addCallback(
            selector, routeCallback,
            if (active) androidx.mediarouter.media.MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN
            else androidx.mediarouter.media.MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY,
        )
    }

    /**
     * The Cast button, all inside Lumora: not connected = the TVs found on this Wi-Fi (plus Samsung
     * Smart View); connected = open the remote or disconnect. No hand-off to other apps.
     */
    private fun showCastPanel() {
        val cast = com.fahadali.lumora.player.cast.Casting.context(this)
        if (cast == null) {
            com.fahadali.lumora.ui.common.Hud.show(this, R.string.cast_unavailable)
            return
        }
        val session = cast.sessionManager.currentCastSession
        if (session != null && session.isConnected) {
            val name = session.castDevice?.friendlyName ?: getString(R.string.cast_tv)
            sheet.list(
                getString(R.string.casting_to, name),
                listOf(getString(R.string.cast_send_this), getString(R.string.cast_open_remote), getString(R.string.cast_disconnect)),
            ) { i ->
                when (i) {
                    0 -> if (castChecksOk()) startCasting(session)
                    1 -> startActivity(android.content.Intent(this, com.fahadali.lumora.player.cast.CastRemoteActivity::class.java))
                    else -> {
                        cast.sessionManager.endCurrentSession(true)
                        com.fahadali.lumora.ui.common.Hud.show(this, R.string.cast_disconnected)
                    }
                }
            }
            return
        }
        val routes = castRoutes(cast)
        val items = if (routes.isEmpty()) listOf(getString(R.string.cast_searching)) else routes.map { it.name }
        sheet.list(getString(R.string.cast), items + getString(R.string.cast_smart_view)) { i ->
            when {
                i == items.size -> openSmartView()
                routes.isEmpty() -> {
                    // Look harder for a moment, then show what turned up.
                    scanForTvs(active = true)
                    com.fahadali.lumora.ui.common.Hud.show(this, R.string.cast_looking)
                    handler.postDelayed({ scanForTvs(active = false); if (!isFinishing) showCastPanel() }, 3500)
                }
                else -> if (castChecksOk()) {
                    listenForCastSession(cast)
                    mediaRouter.selectRoute(routes[i])
                }
            }
        }
    }

    /** Can this source play on a TV? Says why not; warns about audio TVs can't decode. */
    private fun castChecksOk(): Boolean {
        val ch = resolved ?: current ?: return false
        val needsHeaders = !ch.userAgent.isNullOrBlank() || !ch.referrer.isNullOrBlank() || !ch.headers.isNullOrBlank()
        if (!com.fahadali.lumora.player.cast.Casting.canCast(ch.url, needsHeaders)) {
            com.fahadali.lumora.ui.common.Hud.show(this, getString(R.string.cast_source_unsupported), long = true)
            return false
        }
        pickedStreams[current?.url]?.let { st ->
            val risk = com.fahadali.lumora.player.cast.Casting.audioRisk(listOfNotNull(st.name, st.title, st.filename).joinToString(" "))
            if (risk != null) com.fahadali.lumora.ui.common.Hud.show(this, getString(R.string.cast_audio_warning, risk), long = true)
        }
        return true
    }

    private fun listenForCastSession(cast: com.google.android.gms.cast.framework.CastContext) {
        castListener?.let { cast.sessionManager.removeSessionManagerListener(it, com.google.android.gms.cast.framework.CastSession::class.java) }
        val listener = object : com.google.android.gms.cast.framework.SessionManagerListener<com.google.android.gms.cast.framework.CastSession> {
            override fun onSessionStarted(s: com.google.android.gms.cast.framework.CastSession, id: String) { startCasting(s) }
            override fun onSessionResumed(s: com.google.android.gms.cast.framework.CastSession, wasSuspended: Boolean) = Unit
            override fun onSessionStartFailed(s: com.google.android.gms.cast.framework.CastSession, error: Int) {
                com.fahadali.lumora.ui.common.Hud.show(this@TvPlayerActivity, R.string.cast_failed)
            }
            override fun onSessionEnded(s: com.google.android.gms.cast.framework.CastSession, error: Int) = Unit
            override fun onSessionStarting(s: com.google.android.gms.cast.framework.CastSession) = Unit
            override fun onSessionEnding(s: com.google.android.gms.cast.framework.CastSession) = Unit
            override fun onSessionResuming(s: com.google.android.gms.cast.framework.CastSession, id: String) = Unit
            override fun onSessionResumeFailed(s: com.google.android.gms.cast.framework.CastSession, error: Int) = Unit
            override fun onSessionSuspended(s: com.google.android.gms.cast.framework.CastSession, reason: Int) = Unit
        }
        castListener = listener
        cast.sessionManager.addSessionManagerListener(listener, com.google.android.gms.cast.framework.CastSession::class.java)
    }

    /** Cast lives in More (T50): its row names the TV it is connected to (null: none). */
    private fun castConnectedTo(): String? =
        com.fahadali.lumora.player.cast.Casting.context(this)?.sessionManager?.currentCastSession
            ?.takeIf { it.isConnected }?.let { it.castDevice?.friendlyName ?: getString(R.string.cast_tv) }

    /** Playing on the phone while the TV is casting: one at a time, so the TV session ends. */
    private fun stopCastingForLocalPlay() {
        val manager = com.fahadali.lumora.player.cast.Casting.context(this)?.sessionManager ?: return
        if (manager.currentCastSession?.isConnected != true) return
        manager.endCurrentSession(true)
        com.fahadali.lumora.ui.common.Hud.show(this, R.string.cast_stopped)
    }

    private fun startCasting(session: com.google.android.gms.cast.framework.CastSession) {
        val ch = resolved ?: current ?: return
        val ok = com.fahadali.lumora.player.cast.Casting.load(
            session, ch.url, current?.name ?: ch.name, binding.subtitle.text?.toString(), current?.logo ?: ch.logo,
            live = isLive(), positionMs = placeNow().coerceAtLeast(0),
        )
        if (!ok) {
            com.fahadali.lumora.ui.common.Hud.show(this, R.string.cast_failed)
            return
        }
        player.pause()
        saveProgress()
        startActivity(android.content.Intent(this, com.fahadali.lumora.player.cast.CastRemoteActivity::class.java))
    }

    /**
     * Samsung Smart View (mirror to a TV / Chromecast). Paused here first so sound doesn't play
     * twice; the system's cast panel is the fallback on non-Samsung phones.
     */
    private fun openSmartView() {
        player.pause()
        val intents = listOf(
            android.content.Intent("com.samsung.android.smartmirroring.START_SMART_VIEW"),
            android.content.Intent(android.provider.Settings.ACTION_CAST_SETTINGS),
        )
        for (i in intents) {
            if (runCatching { startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
        com.fahadali.lumora.ui.common.Hud.show(this, R.string.cast_unavailable)
    }

    private fun openExternally() {
        val ch = (if (isStremio) resolved else null) ?: current ?: return
        player.pause()
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(android.net.Uri.parse(ch.url), "video/*")
            .putExtra("title", ch.name)
            .putExtra(Intent.EXTRA_TITLE, ch.name)
        playlistUserAgent?.let { ua -> intent.putExtra("headers", arrayOf("User-Agent", ua)) }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.open_in)))
        } catch (e: android.content.ActivityNotFoundException) {
            com.fahadali.lumora.ui.common.Hud.show(this, R.string.no_external_player)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The TV's "now playing" (the media session's own intent): just to the front, nothing restarts.
        if (intent.action == TvMediaSession.ACTION_SHOW) return
        liveReturn = null
        setIntent(intent)
        load(intent)
    }

    private fun load(intent: Intent) {
        saveProgress()
        // Sent here from a phone: from exactly where it was there, whatever this TV remembers.
        intent.getLongExtra(EXTRA_START_AT, -1).takeIf { it >= 0 }?.let { pendingSeekMs = it; intent.removeExtra(EXTRA_START_AT) }
        playlistId = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1)
        // Another queue or list: nothing of the last one is "Back to" or held any more.
        lastChannel = null
        holdFor = null
        partsFor = null
        infoShownFor = null
        zapGroup = intent.getStringExtra(EXTRA_GROUP)
        zapFavourites = intent.getBooleanExtra(EXTRA_FAVORITES, false)
        lifecycleScope.launch {
            val playlist = repo.getPlaylist(playlistId)
            playlistUserAgent = playlist?.userAgent
            xtream = playlist?.let { repo.xtreamClient(it) }

            val queueUrls = intent.getStringArrayExtra(EXTRA_QUEUE_URLS)
            val linkUrls = intent.getStringArrayExtra(EXTRA_LINK_URLS)
            if (linkUrls != null) {
                // Pasted links: play like live channels (zap, channel list), each with its own
                // headers / DRM. Not tied to a playlist, so nothing is saved for them.
                queueMode = false
                queueItems = emptyList()
                fun arr(k: String): Array<out String?> = intent.getStringArrayExtra(k) ?: emptyArray()
                val names = arr(EXTRA_LINK_NAMES); val uas = arr(EXTRA_LINK_UA); val refs = arr(EXTRA_LINK_REF)
                val hdrs = arr(EXTRA_LINK_HEADERS); val drmT = arr(EXTRA_LINK_DRM_TYPE); val drmK = arr(EXTRA_LINK_DRM_KEY)
                val mans = arr(EXTRA_LINK_MANIFEST)
                fun s(a: Array<out String?>, i: Int) = a.getOrNull(i)?.ifEmpty { null }
                channels = linkUrls.mapIndexed { i, url ->
                    ChannelEntity(
                        id = -(i + 1L), playlistId = -1, position = i,
                        name = s(names, i) ?: url.substringAfterLast('/'),
                        groupTitle = getString(R.string.my_links), url = url, kind = Kind.LIVE,
                        userAgent = s(uas, i), referrer = s(refs, i), headers = s(hdrs, i),
                        drmType = s(drmT, i), drmKey = s(drmK, i), manifestType = s(mans, i),
                    )
                }
                index = intent.getIntExtra(EXTRA_START_INDEX, 0).coerceIn(0, channels.lastIndex.coerceAtLeast(0))
            } else if (queueUrls != null) {
                // Movie / episodes: an ad-hoc queue, not a channel list from the DB.
                queueMode = true
                shuffled = intent.getBooleanExtra(EXTRA_SHUFFLED, false)
                val titles = intent.getStringArrayExtra(EXTRA_QUEUE_TITLES).orEmpty()
                val subtitles = intent.getStringArrayExtra(EXTRA_QUEUE_SUBTITLES).orEmpty()
                val posters = intent.getStringArrayExtra(EXTRA_QUEUE_POSTERS).orEmpty()
                val details = intent.getLongArrayExtra(EXTRA_QUEUE_DETAILS)
                intent.getStringArrayExtra(EXTRA_QUEUE_STREAMS)?.forEachIndexed { i, json ->
                    if (json.isNotEmpty()) runCatching { com.google.gson.Gson().fromJson(json, StreamItem::class.java) }
                        .getOrNull()?.let { pickedStreams[queueUrls[i]] = it }
                }
                queueItems = queueUrls.mapIndexed { i, url ->
                    QueueItem(
                        titles.getOrNull(i).orEmpty(), subtitles.getOrNull(i).orEmpty(), url,
                        posters.getOrNull(i)?.ifEmpty { null },
                        details?.getOrNull(i)?.takeIf { it >= 0 },
                    )
                }
                channels = queueUrls.mapIndexed { i, url ->
                    ChannelEntity(
                        id = -(i + 1L), playlistId = playlistId, position = i,
                        name = titles.getOrNull(i) ?: url.substringAfterLast('/'),
                        groupTitle = subtitles.getOrNull(i).orEmpty(),
                        url = url, kind = Kind.MOVIE, logo = posters.getOrNull(i),
                    )
                }
                index = intent.getIntExtra(EXTRA_START_INDEX, 0).coerceIn(0, channels.lastIndex.coerceAtLeast(0))
                // A single episode (e.g. resumed from Continue watching): fetch its season in the
                // background so next / previous and autoplay work like they do from the series page.
                if (queueItems.size == 1) queueItems[0].detailsChannelId?.let { expandSeason(it, queueItems[0]) }
            } else {
                queueMode = false
                queueItems = emptyList()
                val channelId = intent.getLongExtra(EXTRA_CHANNEL_ID, -1)
                channels = repo.channelsForZapping(
                    playlistId,
                    intent.getStringExtra(EXTRA_KIND) ?: Kind.LIVE,
                    intent.getStringExtra(EXTRA_GROUP),
                    intent.getBooleanExtra(EXTRA_FAVORITES, false),
                )
                index = channels.indexOfFirst { it.id == channelId }.coerceAtLeast(0)
            }
            if (channels.isEmpty()) {
                finish()
                return@launch
            }
            updateQueueButtons()
            play()
        }
    }

    // ── Playback ────────────────────────────────────────────────────────────────

    private fun play(forceHls: Boolean = false) {
        if (liveChannel()) light.resting()
        val channel = current ?: return
        if (!forceHls) {
            retries = 0
            triedHlsFallback = false
        }
        setErrorShown(false)
        audioCard.hide()
        // Until the first frame: films and episodes get the loading cover (their art, a staged
        // status, a filling track); live channels keep the spinner + their name. Nothing looks dead.
        firstFrameShown = false
        resetItemParts(channel)
        if (wantsCover(channel)) showCover(channel) else hideCover(fade = false)
        setSpinner(true)
        val live = channel.kind == Kind.LIVE && !queueMode
        // Live TV: the info bar says it (T49); a link or a film without a cover: its name.
        if (coverFor == null && !live) showBanner(channel.name)
        epgJob?.cancel()
        if (channel.kind == Kind.LIVE) {
            loadBackup(channel)
            loadGuide(channel)
            if (channel.playlistId >= 0) lifecycleScope.launch { repo.markWatched(channel.playlistId, channel.url) }
        } else {
            guideFor = null
            guideNow = null
            guideNext = null
        }
        // Another channel's sound belonged to the picture before.
        if (otherSoundFor != channel.url) otherSound.stop()
        updateHeader()
        if (live) {
            loadFavourite(channel)
            // Every zap (not a retry of the same channel): the info bar says what's on.
            if (infoShownFor != channel.url) showInfoBar(channel)
        } else if (partsReady()) infoBar.hide()
        updateQueueButtons()
        // Autoplay rolled on under the Episodes panel: its "Playing" tag moves.
        episodesPanel?.takeIf { it.isOpen }?.setPlaying(channel.url)

        // Another item: the old one stops now. It played on under the new title while a source was
        // found, and its position was saved as the new one's (an episode "watched" from 40:00).
        if (sourceSetFor != channel.url) {
            player.stop()
            player.clearMediaItems()
            sourceSetFor = null
        }
        // One start at a time: a slow torrent finishing after a quicker pick replaced it.
        playJob?.cancel()
        val token = ++playToken
        startingAt = pendingSeekMs
        // The addons' subtitles are asked for together with the source, so the right one goes in
        // with the stream (attached after READY, the stream would be prepared a second time).
        if (wantsAutoSubs(channel)) startAddonSubs(channel)
        playJob = lifecycleScope.launch {
            // Resume movies / episodes where they were left (this profile's place). Its stored run
            // is read even when a position was handed over (another source, a skipped error clip):
            // a "source" far shorter than the title ran last time is an addon's error clip.
            val pending = pendingSeekMs?.also { pendingSeekMs = null }
            val stored = if (channel.kind != Kind.LIVE) repo.progressFor(playlistId, channel.url) else null
            if (token != playToken) return@launch // zapped or re-picked meanwhile
            val run = stored?.durationMs?.takeIf { it > 0 }
            if (run != null) expectedRun = channel.url to run
            else if (expectedRun?.first != channel.url) expectedRun = null
            // Back after a while: a little before where it stopped, more the longer it was (SmartResume).
            val away = System.currentTimeMillis() - (stored?.updatedAt ?: 0L)
            val resumeAt = pending ?: if (settings.resumePlayback) stored?.positionMs?.let { if (settings.smartResume) com.fahadali.lumora.player.SmartResume.adjust(it, away) else it } else null
            sound.play(channel.url, channel.kind == Kind.LIVE)
            startingAt = resumeAt
            val target = if (channel.url.startsWith("stremio:")) resolveStremio(channel, token) ?: return@launch else channel
            if (token != playToken) return@launch
            resolved = target
            findChapters(target)
            // What the user added for this title, plus the addons' match if it's back in time.
            val side = sideSubtitles(channel, target)
            if (token != playToken) return@launch
            val source = sources.create(target, playlistUserAgent, forceHls, side, ownLook, liveHold.takeIf { !queueMode && current?.kind == Kind.LIVE })
            // Only on screen: a source found after Home played its sound over the TV's home.
            lifecycle.withStarted {
                if (token != playToken) return@withStarted
                startedAtMs = resumeAt
                // Before the source: the session reads it back on the player's own change.
                updateSessionMetadata(channel)
                if (resumeAt != null) player.setMediaSource(source, resumeAt) else player.setMediaSource(source)
                sourceSetFor = channel.url
                wasReady = false
                watchForStall()
                player.prepare()
                // A held start ("Are you still watching?" is up): only an answer starts it, never
                // this (CLAUDE.md's holds rule).
                player.playWhenReady = holdFor != channel.url
                if (coverFor == channel.url) followCoverBuffering()
            }
        }
    }

    /** The running start and its stamp: anything older must not touch the player. */
    private var playJob: Job? = null
    private var playToken = 0
    /** The item whose stream is in the player (progress is only ever saved for it). */
    private var sourceSetFor: String? = null
    /** Sources that died this session: no automatic pick offers them again. */
    private val deadSources = HashSet<String>()

    /** [s] failed for [ch]: never picked again by itself, and not remembered as its source. */
    private fun markDead(ch: ChannelEntity, s: StreamItem) {
        deadSources += s.key()
        if (stremioRepo.recall(ch.url)?.sameAs(s) == true) stremioRepo.forget(ch.url)
        if (lastStream?.sameAs(s) == true) lastStream = null
    }

    /**
     * An addon's error clip ([ErrorClip]: "IP doesn't match", "not found") is playing instead of
     * this Stremio film / episode.
     */
    private fun playingErrorClip(): Boolean {
        val ch = current ?: return false
        if (!isStremio || ch.kind == Kind.LIVE || sourceSetFor != ch.url) return false
        val dur = player.duration
        if (dur == C.TIME_UNSET || player.isCurrentMediaItemLive) return false
        return ErrorClip.looksLike(dur, expectedRun?.takeIf { it.first == ch.url }?.second)
    }

    /** Where the film is: a dead source's clip isn't the film, so the point it was started at counts. */
    /**
     * Left and Right move the film itself ([com.fahadali.lumora.player.LiveScrub], as a finger on the phone's timeline does):
     * the picture at the spot before it is chosen. Not for a playlist in pieces, a torrent or an IPTV film (one connection),
     * nor over mobile data.
     */
    private val liveScrub by lazy { com.fahadali.lumora.player.LiveScrub(player) }

    /** Where the title is: while the remote looks through it, where that began. */
    private fun placeNow(): Long = if (!::player.isInitialized) 0L else liveScrub.from ?: player.currentPosition

    private fun canScrubLive(): Boolean {
        val ch = current ?: return false
        val url = playingUrl ?: return false
        if (isLive() || sourceSetFor != ch.url || !firstFrameShown || coverFor != null || !settings.prefs.getBoolean(KEY_SEEK_PREVIEW, true)) return false
        val local = url.startsWith("/") || url.startsWith("file:") || url.startsWith("content:")
        return local || (isStremio && com.fahadali.lumora.player.ScrubText.framesFrom(url) && !app.isMetered())
    }

    /** The remote stopped at [atMs] (null: Back, the film goes on from where it was). The states meanwhile were kept from the screen. */
    private fun endScrub(atMs: Long?) {
        if (!liveScrub.active) return
        liveScrub.end(atMs)
        val waits = player.playbackState == Player.STATE_BUFFERING
        setSpinner(waits)
        playButtonHidden = waits
        binding.btnPlayPause.alpha = if (waits) 0f else 1f
        handler.removeCallbacks(stuckCheck)
        if (waits) handler.postDelayed(stuckCheck, PlayerRules.STUCK_AFTER_MS)
    }

    private fun filmPosition(): Long = if (playingErrorClip()) startedAtMs ?: 0L else placeNow()

    /**
     * [playingErrorClip]: that source is dead. The next one starts where this one was meant to.
     * After a few in a row (a debrid service refusing this network sends one for every link), the
     * error card and the sources instead of trying them all.
     */
    private fun skipErrorClip() {
        val ch = current ?: return
        val start = startedAtMs
        player.stop()
        pickedStreams.remove(ch.url)?.let { markDead(ch, it) }
        val skips = (clipSkips?.takeIf { it.first == ch.url }?.second ?: 0) + 1
        clipSkips = ch.url to skips
        pendingSeekMs = start?.takeIf { it > 0 }
        if (skips >= MAX_CLIP_SKIPS) {
            binding.errorText.text = getString(R.string.player_err_clips)
            setErrorCaption(null)
            setErrorShown(true, errorActions())
            showSources()
            return
        }
        clipFor = ch.url
        play()
    }

    /**
     * A Stremio title / episode: use the stream picked on the details page, else the one used
     * last time, else ask every stream addon and take the best match (same addon / binge group as
     * the previous episode, like Stremio's autoplay). Null (with the error card) when nothing plays.
     */
    private suspend fun resolveStremio(ch: ChannelEntity, token: Int): ChannelEntity? {
        val (type, id) = Stremio.parseKey(ch.url) ?: return null
        val auto = pickedStreams[ch.url] == null
        // The next episode's source was looked for while its card showed (T41): that answer first.
        if (auto) awaitPreload(ch)
        if (token != playToken) return null
        val s = pickedStreams[ch.url] ?: run {
            setSpinner(true)
            showBanner(getString(R.string.stremio_finding_source))
            val hint = (lastStream ?: stremioRepo.recall(ch.url))?.takeIf { it.key() !in deadSources }
            stremioRepo.autoPick(type, id, hint, exclude = deadSources.toSet()) { answered, total ->
                // The loading cover says how far the search is ("Asking addons… 3 of 5").
                runOnUiThread {
                    if (current === ch && token == playToken && total > 0) {
                        showBanner(getString(R.string.stremio_searching_n, answered, total))
                        if (coverFor == ch.url) cover.progress(COVER_SEARCH_SHARE * answered / total)
                    }
                }
            }
        }
        // Zapped away or another source picked meanwhile: not ours to show or start.
        if (token != playToken) return null
        if (s == null || !s.playable) {
            binding.errorText.text = getString(
                when {
                    // Airplane mode / cable out: no addon could answer; that's the thing to say.
                    offline() -> R.string.player_err_offline
                    stremioRepo.lastTorrentOnly -> R.string.stremio_only_torrents
                    else -> R.string.stremio_no_source
                }
            )
            setErrorCaption(null)
            setErrorShown(true, errorActions())
            return null
        }
        pickedStreams[ch.url] = s
        lastStream = s
        stremioRepo.remember(ch.url, s)
        // A film's header names the source playing (T55).
        if (current === ch) updateHeader()
        // Which source: under the title on the cover; a short banner when it was picked for you.
        if (current === ch && (auto || coverFor == ch.url)) {
            val label = com.fahadali.lumora.data.stremio.SourcePrefs.label(s)
            showBanner(
                when {
                    clipFor == ch.url -> getString(R.string.player_source_clip, label)
                    stallFor == ch.url -> getString(R.string.player_source_stalled, label)
                    expiredFor == ch.url -> getString(R.string.player_last_expired, label)
                    coverFor == ch.url -> label
                    else -> getString(R.string.source_auto_picked, label)
                }
            )
            if (coverFor == ch.url) cover.progress(COVER_PICKED)
        }
        if (clipFor == ch.url) clipFor = null
        if (stallFor == ch.url) stallFor = null
        if (expiredFor == ch.url) expiredFor = null
        if (s.direct) app.torrentsIfStarted?.stop()
        val url = if (s.direct) s.url!! else streamTorrent(s, token) ?: return null
        if (token != playToken) return null
        return ch.copy(
            url = url,
            userAgent = s.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value,
            referrer = s.headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value,
            headers = s.headers.filterKeys { !it.equals("User-Agent", true) && !it.equals("Referer", true) }
                .entries.joinToString("\n") { "${it.key}: ${it.value}" }.ifEmpty { null },
            manifestType = s.manifestType,
        )
    }

    private val torrentTick: Runnable = object : Runnable {
        override fun run() {
            if (player.playbackState != Player.STATE_BUFFERING) return
            app.torrentsIfStarted?.status()?.let { showTorrentStatus(it) }
            handler.postDelayed(this, 1000)
        }
    }

    /** Torrent source: start the built-in engine and show its progress until the opening is ready. */
    private suspend fun streamTorrent(s: StreamItem, token: Int): String? {
        // The engine writes the file to the TV while it plays: never start one that can't fit.
        val need = com.fahadali.lumora.data.stremio.StreamInfo.of(s).sizeBytes
        val free = cacheDir.usableSpace
        if (need > 0 && free < need + TORRENT_SPARE_BYTES) {
            if (token == playToken) {
                binding.errorText.text = getString(
                    R.string.tv_torrent_no_space,
                    android.text.format.Formatter.formatShortFileSize(this, need),
                    android.text.format.Formatter.formatShortFileSize(this, free),
                )
                setErrorCaption(null)
                setErrorShown(true, errorActions())
            }
            return null
        }
        setErrorShown(false)
        setSpinner(true)
        return try {
            app.torrents.prepare(s.infoHash!!, s.fileIdx, s.trackers.orEmpty()) { st ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { if (token == playToken) showTorrentStatus(st, opening = true) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Another pick took over: not a failure to show.
            throw e
        } catch (e: Exception) {
            if (token == playToken) {
                // A torrent that can't be opened isn't picked again by itself (Retry tries the next).
                current?.let { ch -> if (pickedStreams[ch.url] === s) { pickedStreams.remove(ch.url); markDead(ch, s) } }
                binding.errorText.text = getString(R.string.torrent_failed, e.message ?: e.javaClass.simpleName)
                setErrorCaption(null)
                setErrorShown(true, errorActions())
            }
            null
        }
    }

    /** [opening]: numbers for the opening pieces (prepare), which fill the cover's track. */
    private fun showTorrentStatus(st: com.fahadali.lumora.data.torrent.TorrentEngine.Status, opening: Boolean = false) {
        val text = when (st) {
            com.fahadali.lumora.data.torrent.TorrentEngine.Status.FindingPeers -> getString(R.string.torrent_finding_peers)
            is com.fahadali.lumora.data.torrent.TorrentEngine.Status.Downloading -> getString(
                R.string.torrent_progress, st.peers,
                android.text.format.Formatter.formatShortFileSize(this, st.bytesPerSecond), st.percent,
            )
        }
        if (opening && coverFor != null && st is com.fahadali.lumora.data.torrent.TorrentEngine.Status.Downloading) {
            cover.progress(COVER_PICKED + (COVER_OPENED - COVER_PICKED) * (st.percent / 100f).coerceIn(0f, 1f))
        }
        showBanner(text)
    }

    /**
     * Stremio: every addon's sources for what's playing (T48), in the live list that opens AT ONCE
     * and fills in as each addon answers (StremioRepository.streamResults: an addon that failed no
     * longer looks like one with nothing). Best first as on the Sources page (StreamInfo.BEST_FIRST),
     * with today's labels, the one playing tagged "Playing"; the focused row never moves as answers
     * come in (TvPlayerSheet.live). An addon that didn't answer is a note row: OK asks it again and
     * merges its answer. A chip per addon once more than one has sources. A pick plays from where the
     * film is (filmPosition: an error clip's few seconds are not). Never hides the video.
     */
    private fun showSources() {
        val ch = current ?: return
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        val repo = stremioRepo
        sourcesJobs.forEach { it.cancel() }
        sourcesJobs.clear()
        val total = repo.streamAddonCount(type, id)
        // By addon (its manifest url): what it sent, or that it failed / is being asked again.
        val found = LinkedHashMap<String, List<StreamItem>>()
        val failed = LinkedHashMap<String, com.fahadali.lumora.data.stremio.Addon>()
        val retrying = LinkedHashMap<String, com.fahadali.lumora.data.stremio.Addon>()
        // Each stream's info worked out once (the list is rebuilt on every answer).
        val infos = HashMap<StreamItem, StreamInfo>()
        var answered = 0
        var filter: String? = null
        // The same rules as the Sources page: torrents only when on (they download to the TV), the
        // profile's main addon first, then its pins.
        val sourcePrefs = app.settings.prefs
        val torrentsOk = !com.fahadali.lumora.data.stremio.SourcePrefs.torrentsBlocked(sourcePrefs, app.isMetered())
        val mainAddon = com.fahadali.lumora.data.stremio.SourcePrefs.mainAddon(sourcePrefs, repo.profileId)
        val pinnedAddons = com.fahadali.lumora.data.stremio.SourcePrefs.pins(sourcePrefs, repo.profileId)
        var openedOnMain = false
        var byKey: Map<String, StreamItem> = emptyMap()
        lateinit var list: TvPlayerSheet.LiveList
        val t = PerfLog.now()

        fun join(a: String, b: String?) = if (b == null) a else getString(R.string.tv_r3src_status_join, a, b)

        fun render() {
            if (!list.isOpen) return
            val playing = pickedStreams[ch.url]
            val ranked = found.values.flatten().filter { it.playable && !it.wrong && (torrentsOk || !it.torrent) }
                .map { it to infos.getOrPut(it) { StreamInfo.of(it) } }
                .sortedWith(
                    compareBy<Pair<StreamItem, StreamInfo>> { if (it.first.addonName == mainAddon) 0 else 1 }
                        .thenBy { if (it.first.addonName in pinnedAddons) 0 else 1 }
                        .then(StreamInfo.BEST_FIRST),
                )
                .distinctBy { it.first.key() }
            val addons = ranked.map { it.first.addonName }.distinct()
            if (filter != null && filter !in addons) filter = null
            // Opens on the main addon's chip as soon as it has sources (once: then the user's choice rules).
            if (!openedOnMain && filter == null && mainAddon != null && mainAddon in addons) {
                openedOnMain = true
                filter = mainAddon
            }
            val shown = ranked.filter { filter == null || it.first.addonName == filter }
            byKey = shown.associate { it.first.key() to it.first }
            val rows = ArrayList<TvPlayerSheet.LiveRow>(shown.size + failed.size + retrying.size)
            shown.forEach { (s, i) ->
                rows += TvPlayerSheet.LiveRow(s.key(), i.title, s, i, playing = playing != null && s.sameAs(playing))
            }
            // The addons that didn't answer: one note each, OK asks it again.
            failed.forEach { (k, a) -> rows += TvPlayerSheet.LiveRow(ROW_FAILED + k, getString(R.string.tv_r3src_note_failed, a.manifest.name)) }
            retrying.forEach { (k, a) -> rows += TvPlayerSheet.LiveRow(ROW_FAILED + k, getString(R.string.tv_r3src_note_retrying, a.manifest.name)) }
            list.submit(rows)
            val chips: List<CharSequence> = if (addons.size > 1) {
                listOf<CharSequence>(getString(R.string.all_sources)) + addons.map { a ->
                    val mark = when (a) { mainAddon -> "◆  "; in pinnedAddons -> "★  "; else -> "" }
                    "$mark$a  ${ranked.count { it.first.addonName == a }}"
                }
            } else emptyList()
            list.setFilters(chips, if (filter == null) 0 else addons.indexOf(filter) + 1) { i ->
                filter = if (i == 0) null else addons.getOrNull(i - 1)
                render()
            }
            val st = TvSourcesRules.status(
                total = total, pending = (total - answered).coerceAtLeast(0), failed = failed.size, retrying = retrying.size,
                sources = ranked.size, anyItems = found.values.any { it.isNotEmpty() },
            )
            val missing = when {
                retrying.isNotEmpty() -> resources.getQuantityString(R.plurals.tv_r3src_status_retrying, retrying.size, retrying.size)
                failed.isNotEmpty() -> resources.getQuantityString(R.plurals.tv_r3src_status_failed, failed.size, failed.size)
                else -> null
            }
            list.setStatus(
                when (st.line) {
                    TvSourcesRules.Line.NO_ADDONS -> getString(R.string.tv_r3src_no_addons)
                    TvSourcesRules.Line.SEARCHING -> getString(R.string.tv_r3pl_sources_asking, st.answered, st.total)
                    TvSourcesRules.Line.ALL_FAILED -> getString(R.string.tv_r3src_all_failed)
                    TvSourcesRules.Line.ASKING_AGAIN -> getString(R.string.tv_r3src_asking_again)
                    TvSourcesRules.Line.NONE_FOUND -> join(getString(R.string.tv_r3src_none_found), missing)
                    TvSourcesRules.Line.SOURCES -> join(resources.getQuantityString(R.plurals.tv_r3pl_sources_n, ranked.size, ranked.size), missing)
                    TvSourcesRules.Line.CHECKING, TvSourcesRules.Line.AIRS -> null
                }
            )
        }

        fun onAnswer(r: StremioRepository.AddonResult) {
            val k = r.addon.manifestUrl
            answered++
            when (r) {
                is StremioRepository.AddonResult.Ok -> found[k] = found[k].orEmpty() + r.items
                is StremioRepository.AddonResult.Failed -> failed[k] = r.addon
            }
            if (answered == total) PerfLog.log("tv player sources: $total addons answered, ${failed.size} failed, +${PerfLog.now() - t}ms")
            render()
        }

        // OK on a row: a source plays (from where the film is); on a note, that addon is asked again.
        fun pick(key: String) {
            if (key.startsWith(ROW_FAILED)) {
                // Asked again: the note says so, and its answer is merged in where it lands.
                val k = key.removePrefix(ROW_FAILED)
                val a = failed.remove(k) ?: return
                retrying[k] = a
                render()
                sourcesJobs += lifecycleScope.launch {
                    val r = repo.streamResultFrom(a, type, id)
                    retrying.remove(k)
                    when (r) {
                        is StremioRepository.AddonResult.Ok -> found[k] = found[k].orEmpty() + r.items
                        is StremioRepository.AddonResult.Failed -> failed[k] = a
                    }
                    render()
                }
                return
            }
            val choice = byKey[key] ?: return
            val playing = pickedStreams[ch.url]
            // The one playing, picked again: nothing to restart.
            if (playing != null && choice.sameAs(playing) && sourceSetFor == ch.url && !binding.error.isVisible) return
            if (current !== ch) return
            // Where the film is (an error clip's few seconds are not); nothing of this title in the
            // player: its stored place, as play() finds it.
            val pos = if (sourceSetFor == ch.url) filmPosition() else null
            pickedStreams[ch.url] = choice
            lastStream = choice
            pendingSeekMs = pos?.takeIf { !isLive() && it > 0 }
            play()
        }

        list = sheet.live(
            getString(R.string.sources),
            onPick = { key -> pick(key) },
            onClose = {
                sourcesJobs.forEach { it.cancel() }
                sourcesJobs.clear()
            },
        )
        render()
        sourcesJobs += lifecycleScope.launch { repo.streamResults(type, id).collect { onAnswer(it) } }
    }

    /**
     * Another channel of the list (a zap, a number, the channel list, Back to). The one left becomes
     * "Back to …" (not when a rescue moved to another feed of the same channel), and the intent follows
     * the channel. Live: the info bar says what's on instead of a banner.
     */
    private fun jumpTo(newIndex: Int) {
        if (newIndex == index || newIndex !in channels.indices) return
        // The user's own switch: every feed may be tried again by a later rescue.
        val rescue = rescuing
        if (!rescuing) rescueTried.clear()
        rescuing = false
        saveProgress()
        if (!rescue && !queueMode) lastChannel = current
        index = newIndex
        followIntent()
        play()
        binding.root.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        // The loading cover and the info bar already name it.
        if (coverFor == null && !liveChannel()) showBanner(current?.name.orEmpty())
    }

    /**
     * The intent follows what plays (R3-06's rule on the phone): the channel and the group it was
     * picked from, so what reads it later (a restart, a catch-up's Back to live) finds this channel.
     */
    private fun followIntent() {
        val ch = current ?: return
        if (queueMode || ch.id <= 0) return
        intent.putExtra(EXTRA_CHANNEL_ID, ch.id)
            .putExtra(EXTRA_GROUP, zapGroup)
            .putExtra(EXTRA_FAVORITES, zapFavourites)
    }

    /**
     * Media3 puts subtitles inside the video frame, so a zoomed / cropped picture (bigger than the
     * screen, e.g. on the unfolded display) carried them off-screen. Keep them on the player's own
     * full-size layer instead, always laid out against what's actually visible.
     */
    private fun liftSubtitlesOutOfVideo() {
        val sv = binding.playerView.subtitleView ?: return
        val parent = sv.parent as? android.view.ViewGroup ?: return
        if (parent === binding.playerView) return
        parent.removeView(sv)
        binding.playerView.addView(
            sv, 1,
            android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    /** Anime's styled subtitles in their own look (at 720p: a TV's processor draws them); the plain ones step aside for it. */
    private val ownLook by lazy {
        com.fahadali.lumora.player.OwnLook(this, 1280 * 720) { wearLook() }.also { it.wanted = settings.prefs.getBoolean(KEY_OWN_LOOK, true) }
    }

    private fun wearLook() {
        ownLook.wear()
        binding.playerView.subtitleView?.visibility = if (ownLook.shows) View.INVISIBLE else View.VISIBLE
        subtitles.ownLook = if (ownLook.there) ownLook.wanted else null
        tracksPanel?.lookChanged()
    }

    private fun applyAspect() {
        val parent = binding.playerView.parent as android.view.View
        AspectMode.from(resizeModeIndex).apply(binding.playerView, parent.width, parent.height)
    }

    /**
     * The queue or the list changed (it grew around a resumed episode, an item started): Episodes and
     * Next episode follow it. Also after adoptQueue (Episodes went missing after a resume, because
     * play() looked before the season was in).
     */
    private fun updateQueueButtons() {
        updateActions()
    }

    /**
     * A single episode (e.g. resumed from Continue watching): the rest of the SHOW in watching order
     * (EpisodeOrder: this season, then the next ones), so next / previous and autoplay carry on past
     * the finale. Episodes that haven't aired yet stay out (autoplay landed on "No playable source"),
     * except the one playing. Each item keeps its own "Show · Season N".
     */
    private fun expandSeason(seriesChannelId: Long, current: QueueItem) = lifecycleScope.launch {
        if (current.url.startsWith("stremio:")) {
            expandStremioSeason(seriesChannelId, current)
            return@launch
        }
        val client = xtream ?: return@launch
        val series = repo.getChannel(seriesChannelId)?.takeIf { it.kind == Kind.SERIES && it.streamId != null } ?: return@launch
        val info = try {
            client.seriesInfo(series.streamId!!)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return@launch
        val ep = info.episodes.values.flatten().firstOrNull { client.episodeUrl(it.id, it.containerExt) == current.url }
            ?: return@launch
        val whole = com.fahadali.lumora.data.EpisodeOrder.whole(info.episodes, ep.season) { it.number }
            .filter { it.id == ep.id || !com.fahadali.lumora.data.AirDates.upcoming(it.airDate) }
        if (whole.size < 2 || !queueMode || queueItems.size != 1 || queueItems[0].url != current.url) return@launch
        val items = whole.map {
            QueueItem(
                title = getString(R.string.episode_n_title, it.number, it.title),
                subtitle = "${series.name} · ${getString(R.string.season_n, it.season)}",
                url = client.episodeUrl(it.id, it.containerExt),
                poster = it.image ?: series.logo,
                detailsChannelId = series.id,
            )
        }
        adoptQueue(items, current.url)
    }

    /** Stremio episode resumed on its own: the rest of the show from the addon's meta (see [expandSeason]). */
    private suspend fun expandStremioSeason(seriesChannelId: Long, current: QueueItem) {
        val (_, seriesId) = repo.getChannel(seriesChannelId)?.url?.let { Stremio.parseKey(it) } ?: return
        val (_, videoId) = Stremio.parseKey(current.url) ?: return
        // Not the saved copy: a queue needs the newest episodes (last night's included).
        val meta = try {
            stremioRepo.meta(Stremio.TYPE_SERIES, seriesId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return
        val v = meta.videos.firstOrNull { it.id == videoId } ?: return
        val whole = com.fahadali.lumora.data.EpisodeOrder.whole(meta.videos.groupBy { it.season }, v.season) { it.episode }
            .filter { it.id == videoId || !com.fahadali.lumora.data.AirDates.upcoming(com.fahadali.lumora.data.AirDates.parse(it.released)) }
        if (whole.size < 2 || !queueMode || queueItems.size != 1 || queueItems[0].url != current.url) return
        val items = whole.map {
            QueueItem(
                title = getString(R.string.episode_n_title, it.episode, it.title),
                subtitle = "${meta.preview.name} · ${getString(R.string.season_n, it.season)}",
                url = Stremio.key(Stremio.TYPE_SERIES, it.id),
                poster = it.thumbnail ?: meta.preview.poster,
                detailsChannelId = seriesChannelId,
            )
        }
        adoptQueue(items, current.url)
    }

    /** The grown queue takes over around the item playing ([playingUrl]). */
    private fun adoptQueue(items: List<QueueItem>, playingUrl: String) {
        val at = items.indexOfFirst { it.url == playingUrl }.takeIf { it >= 0 } ?: return
        val playing = channels.getOrNull(index)?.takeIf { it.url == playingUrl } ?: return
        queueItems = items
        // Keep the very object being resolved / played, or play() would think we zapped away.
        channels = items.mapIndexed { i, q ->
            if (i == at) return@mapIndexed playing
            ChannelEntity(
                id = -(i + 1L), playlistId = playlistId, position = i, name = q.title,
                groupTitle = q.subtitle, url = q.url, kind = Kind.MOVIE, logo = q.poster,
            )
        }
        index = at
        updateQueueButtons()
    }

    /**
     * Next / previous: a channel list is a ring; an episode queue stops at its ends (Next on the
     * finale played episode 1). [finished]: the one left is over (the next card, autoplay): saved as
     * played to its end.
     */
    private fun zap(delta: Int, finished: Boolean = false) {
        if (channels.size < 2) return
        if (!queueMode) {
            jumpTo((index + delta).mod(channels.size))
            return
        }
        if (index + delta !in channels.indices) return
        saveProgress(finished = finished)
        index += delta
        play()
        // The loading cover already names it.
        if (coverFor == null) showBanner(current?.name.orEmpty())
    }

    /** Next / Previous can go somewhere (the media session's commands, the remote's keys). */
    private fun canStep(delta: Int): Boolean =
        channels.size >= 2 && (!queueMode || index + delta in channels.indices)

    /**
     * What's on [channel] now and next (T49): the guide (EpgRepository, its tvg-id, the next six
     * hours), else the Xtream panel's short EPG. The header's line and the info bar follow it.
     */
    private fun loadGuide(channel: ChannelEntity) {
        if (guideFor != channel.url) {
            guideFor = null
            guideNow = null
            guideNext = null
        }
        val pid = owner(channel)
        epgJob = lifecycleScope.launch {
            val t = PerfLog.now()
            val now = System.currentTimeMillis()
            var pair: Pair<ProgrammeEntity?, ProgrammeEntity?> = null to null
            val key = channel.tvgId?.takeIf { it.isNotBlank() }
            if (key != null && pid > 0) {
                val list = try {
                    app.epg.programmesFor(pid, listOf(key), now, now + GUIDE_WINDOW_MS)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
                pair = TvPanelRules.nowNext(list, now)
            }
            // No guide for it: the panel's own short EPG (Xtream).
            val client = xtream
            val streamId = channel.streamId
            if (pair.first == null && pair.second == null && client != null && streamId != null) {
                val entries = try {
                    client.shortEpg(streamId, 3)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
                val programmes = entries.map {
                    ProgrammeEntity(playlistId = pid, channelKey = key.orEmpty(), startMs = it.startMs, endMs = it.endMs, title = it.title, description = it.description)
                }
                pair = TvPanelRules.nowNext(programmes, now)
            }
            if (current !== channel) return@launch
            guideFor = channel.url
            guideNow = pair.first
            guideNext = pair.second
            PerfLog.log("tv player guide: ${channel.name} ${if (pair.first != null) "now known" else "nothing on"} +${PerfLog.now() - t}ms")
            updateHeader()
            updateSessionMetadata(channel)
            when {
                // The zap's info bar was waiting for it.
                infoWanted == channel.url -> showInfoBarNow(channel)
                // Up already (the wait ran out): now with the programme.
                partsReady() && infoBar.isShown && pair.first != null -> showInfoBarNow(channel)
            }
        }
    }

    private var keeping: Job? = null
    private val placeTick: Runnable = object : Runnable {
        override fun run() {
            handler.postDelayed(this, PlayerRules.KEEP_PLACE_MS)
            keepPlace()
        }
    }

    /** The title's place while it plays ([PlayerRules.KEEP_PLACE_MS]): here only, the account hears it on leaving ([saveProgress]). */
    private fun keepPlace() {
        if (!::player.isInitialized || !player.isPlaying || dozing) return
        val ch = current ?: return
        if (ch.kind == Kind.LIVE || player.isCurrentMediaItemLive || sourceSetFor != ch.url) return
        if ((coverFor != null && !coverMedia) || playingErrorClip()) return
        val dur = player.duration
        val pos = placeNow()
        if (dur == C.TIME_UNSET || !PlayerRules.keepsPlace(pos, dur, creditsStart(dur))) return
        val item = queueItems.getOrNull(index)
        val meta = WatchProgressEntity(
            url = ch.url, positionMs = pos, durationMs = dur,
            playlistId = playlistId.takeIf { it >= 0 },
            title = item?.title ?: ch.name,
            subtitle = item?.subtitle ?: ch.groupTitle,
            poster = item?.poster ?: ch.logo,
            detailsChannelId = item?.detailsChannelId,
        )
        keeping = app.appScope.launch { repo.saveProgress(playlistId, ch.url, pos, dur, meta, push = false) }
    }

    /**
     * Saves where the item is, on the app's scope (this often runs while the activity finishes). The
     * save: null when nothing was saved. [finished]: the one left is over (the next card, autoplay):
     * saved as played to its end. At or past its known credits counts as finished too (R1-03: leaving
     * an anime at its ending by Next left it unticked with a resume point). A doze's save keeps the
     * place as left (PlayerRules.savedPosition: no tick, no Up next). Its untick waits for the saves
     * still running ([inFlightSaves]).
     */
    private fun saveProgress(finished: Boolean = false): Job? {
        if (!::player.isInitialized) return null
        // This one has the last word.
        keeping?.cancel()
        val ch = current ?: return null
        if (ch.kind == Kind.LIVE || player.isCurrentMediaItemLive) return null
        // Another item's stream still in the player (a source being found): not this one's place.
        if (sourceSetFor != ch.url) return null
        // Loading cover up, this item's new stream not set yet: the stopped player holds the old one.
        if (coverFor != null && !coverMedia) return null
        // A dead source's error clip: its few seconds are not where the film is (no resume point,
        // no Stremio / Trakt push, no Up next).
        if (playingErrorClip()) return null
        val dur = player.duration
        if (dur == C.TIME_UNSET) return null
        val pos = PlayerRules.savedPosition(placeNow(), dur, dozing)
        val credits = if (dozing) null else creditsStart(dur)
        val atCredits = TvPlayerActions.savesAsFinished(pos, dur, credits, finished, dozing)
        val item = queueItems.getOrNull(index)
        val meta = WatchProgressEntity(
            url = ch.url, positionMs = pos, durationMs = dur,
            playlistId = playlistId.takeIf { it >= 0 },
            title = item?.title ?: ch.name,
            subtitle = item?.subtitle ?: ch.groupTitle,
            poster = item?.poster ?: ch.logo,
            detailsChannelId = item?.detailsChannelId,
        )
        // Finished an episode with another one queued after it: that one becomes "Up next" when it
        // can be reopened (its show's row, or a Stremio episode key: T30, opened from TV Search).
        val next = if (queueMode && !shuffled && (pos > dur * 0.95 || atCredits)) queueItems.getOrNull(index + 1) else null
        // App scope: this often runs while the activity is finishing.
        val save = app.appScope.launch {
            // At the credits: saved as played to its end, so the repository ticks it, forgets its
            // resume point and tells Stremio / Trakt, exactly as it does for the last 5%.
            if (atCredits) repo.saveProgress(playlistId, ch.url, dur, dur, meta)
            else repo.saveProgress(playlistId, ch.url, pos, dur, meta)
            if (next != null && TvPlayerActions.savesUpNext(next.url, next.detailsChannelId)) {
                repo.saveUpNext(
                    WatchProgressEntity(
                        url = next.url, positionMs = 0, durationMs = 0,
                        playlistId = playlistId.takeIf { it >= 0 },
                        title = next.title, subtitle = next.subtitle, poster = next.poster,
                        detailsChannelId = next.detailsChannelId,
                    )
                )
            }
        }
        inFlightSaves.removeAll { it.isCompleted }
        inFlightSaves += save
        return save
    }

    /** Icon currently shown on the centre button (null = not set yet). */
    private var playIconShown: Boolean? = null
    /** Buffering: the spinner has the centre (the button stays, see-through, keeping its focus). */
    private var playButtonHidden = false

    /** Pause ⇄ play: a quick shrink-fade, swap, and a soft spring back. No-op if unchanged. */
    private fun setPlayIcon(playing: Boolean) {
        if (playIconShown == playing) return
        playIconShown = playing
        val b = binding.btnPlayPause
        val icon = if (playing) R.drawable.tv_ic_pause else R.drawable.tv_ic_play
        b.animate().cancel()
        if (!b.isShown) {
            b.setImageResource(icon)
            b.scaleX = 1f; b.scaleY = 1f; b.alpha = if (playButtonHidden) 0f else 1f; b.rotation = 0f
            return
        }
        b.rotation = 0f
        b.animate().scaleX(0.7f).scaleY(0.7f).alpha(0f).setDuration(90)
            .setInterpolator(com.fahadali.lumora.ui.common.Motion.ACCELERATE)
            .withEndAction {
                b.setImageResource(icon)
                b.animate().scaleX(1f).scaleY(1f).alpha(if (playButtonHidden) 0f else 1f).setDuration(240)
                    .setInterpolator(com.fahadali.lumora.ui.common.Motion.spring(1.4f)).start()
            }.start()
    }

    private val playerListener = object : Player.Listener {
        override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) =
            second.over(cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n"), cueGroup.cues.isNotEmpty())

        override fun onPlaybackStateChanged(state: Int) {
            // An addon's error clip instead of the film: never saved, ticked or rolled on from; the
            // next source starts where this one was meant to.
            if ((state == Player.STATE_READY || state == Player.STATE_ENDED) && playingErrorClip()) {
                skipErrorClip()
                return
            }
            if (liveScrub.active) return
            // Loading cover: this item's own stream is ready (short fade), or ended before it was.
            // Sound handed over raw (a soundbar) is started twice behind it (WarmSound); decoded here it is in step as it is.
            if (coverMedia && state == Player.STATE_READY) warmSound.begin({ rawSound }) { hideCover(fade = true) }
            if (coverMedia && state == Player.STATE_ENDED) hideCover(fade = false)
            if (state == Player.STATE_READY) firstFrameShown = true // audio-only streams never render a frame
            if (state == Player.STATE_READY) maybeAutoSubtitles()
            if (state == Player.STATE_READY) loadSecond()
            // Live and stuck buffering for a while after it had played: another feed (LiveRescue).
            when (state) {
                Player.STATE_READY, Player.STATE_ENDED -> { handler.removeCallbacks(stallTick); stall.reset(); wasReady = state == Player.STATE_READY }
                // Ran dry while playing. One that is being tried again after an error keeps its count.
                Player.STATE_BUFFERING -> if (wasReady) { wasReady = false; watchForStall() }
            }
            handler.removeCallbacks(stuckCheck)
            if (state == Player.STATE_BUFFERING) handler.postDelayed(stuckCheck, PlayerRules.STUCK_AFTER_MS)
            handler.removeCallbacks(stallCheck)
            if (state == Player.STATE_BUFFERING && isLive() && firstFrameShown) handler.postDelayed(stallCheck, STALL_MS)
            handler.removeCallbacks(forgetTried)
            if (state == Player.STATE_READY) handler.postDelayed(forgetTried, GOOD_PLAY_MS)
            setSpinner(state == Player.STATE_BUFFERING ||
                (!firstFrameShown && state == Player.STATE_IDLE && !binding.error.isVisible))
            // Torrent still filling in: say how it's going while we wait.
            handler.removeCallbacks(torrentTick)
            if (state == Player.STATE_BUFFERING && pickedStreams[current?.url]?.torrent == true) handler.post(torrentTick)
            // Spinner and play button share the centre: never show both. By alpha, not INVISIBLE:
            // that dropped its focus onto Previous, and the next OK changed channel.
            playButtonHidden = state == Player.STATE_BUFFERING
            binding.btnPlayPause.animate().cancel()
            binding.btnPlayPause.alpha = if (playButtonHidden) 0f else 1f
            if (state == Player.STATE_READY) {
                retries = 0
                clipSkips = null // a real stream: error clips count from 0 again
                // Its own stream is in: the remote's media session (made after this event, not
                // inside the player's own callback), then what is looked up once per item, off the
                // start's path (skip segments, the post-film picks).
                handler.post { ensureSession() }
                loadSegments()
                loadPostPicks()
                refreshBadges()
            }
            // Episodes: roll on to the next one. Ticked in the title's own profile.
            if (state == Player.STATE_ENDED && !isLive()) current?.let { ch ->
                if (playlistId >= 0) app.watchedFor(playlistId).set(ch.url, true)
            }
            if (state == Player.STATE_ENDED && queueMode) {
                val ch = current
                // The end of the queue after episodes rolled on by themselves and a long while with
                // nobody there: a doze (the phone's rule). A film watched to its end untouched is not.
                val doze = ch != null && index >= channels.lastIndex && autoplaysUntouched > 0 &&
                    com.fahadali.lumora.player.BedtimeController.dozed(lastKeyAt, System.currentTimeMillis())
                if (ch != null && !doze) lifecycleScope.launch { repo.saveProgress(playlistId, ch.url, 0, 0) }
                when {
                    // A recording from the guide is over: the channel goes on.
                    liveReturn != null -> backToLive()
                    index < channels.lastIndex && settings.autoplayNext -> rollOn(auto = true)
                    index < channels.lastIndex -> finish()
                    // A film's end with "Because you watched" picks: the card stays a while.
                    holdOnPostCard() -> Unit
                    else -> {
                        if (doze && ch != null) {
                            endedUntouched += ch.url
                            rememberDoze()
                        }
                        finish()
                    }
                }
            }
            updateProgress()
        }

        override fun onRenderedFirstFrame() {
            firstFrameShown = true
            if (coverFor == null) sayAge()
            binding.buffering.isVisible = false
            audioCard.hide()
        }

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            // Sound but no picture (radio, audio-only files): artwork instead of a black screen.
            val groups = tracks.groups
            if (groups.isEmpty()) return
            enforceAudioLanguage(tracks)
            val video = groups.any { it.type == C.TRACK_TYPE_VIDEO }
            val audio = groups.any { it.type == C.TRACK_TYPE_AUDIO }
            val ch = current
            if (!video && audio && ch != null) {
                audioCard.show(ch.name, ch.logo)
                audioCard.setPlaying(player.isPlaying)
            } else audioCard.hide()
            refreshBadges()
            // Audio & subtitles open: its rows follow (a track picked, a file attached).
            refreshTracksPanel()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying && controlsShown) scheduleHide()
            audioCard.setPlaying(isPlaying)
            updatePipParams()
            // The next card's countdown waits while the video doesn't play.
            syncParts()
        }

        // The button shows what the user asked for (play / pause), not isPlaying: that flips off
        // and on during every buffering stall and restarted the morph half way (the glitch).
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            holdLive(paused = !playWhenReady)
            setPlayIcon(playWhenReady)
            binding.root.keepScreenOn = playWhenReady
            if (playWhenReady) hidePause() else scheduleHide()
            if (playWhenReady) stopCastingForLocalPlay()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            updatePipParams()
            applyHdrMode()
            refreshBadges()
        }

        override fun onPlayerError(error: PlaybackException) {
            when {
                error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                    // Live from here on: nothing is kept any more.
                    liveHold.toLive()
                    player.seekToDefaultPosition()
                    player.prepare()
                }
                // A Stremio link the server refuses or no longer has (debrid links expire): three more tries never
                // helped. The next source at once, from the same place, as on the phone.
                isStremio && httpCodeOf(error) in EXPIRED_CODES && current?.let { pickedStreams[it.url] } != null -> {
                    val ch = current!!
                    pickedStreams.remove(ch.url)?.let { markDead(ch, it) }
                    expiredFor = ch.url
                    pendingSeekMs = placeNow().takeIf { it > 0 && !isLive() }
                    play()
                }
                // Extension-less HLS URLs (common with tokens) get sniffed as progressive and fail.
                !triedHlsFallback && error.errorCode in HLS_FALLBACK_ERRORS -> {
                    triedHlsFallback = true
                    play(forceHls = true)
                }
                retries < MAX_RETRIES -> {
                    retries++
                    showBanner(getString(R.string.reconnecting))
                    // Not if another title (or source) is loading by then, or the card is up.
                    val ch = current
                    handler.postDelayed({
                        if (current === ch && !binding.error.isVisible && (coverFor == null || coverMedia)) player.prepare()
                    }, 1500L * retries)
                }
                // Live and out of retries: another feed of it, if there is one (LiveRescue).
                rescueLive() -> Unit
                else -> {
                    binding.errorText.text = errorWords(error)
                    setErrorCaption(errorCode(error))
                    setErrorShown(true, errorActions())
                    // Stremio: a dead link (expired debrid URL etc.): forget it (here, next time and in
                    // every automatic pick this session) and offer the others. Not when the TV is
                    // offline: that's no fault of the link, and no addon could list the others.
                    current?.takeIf { isStremio && !offline() }?.let { ch ->
                        pickedStreams.remove(ch.url)?.let { markDead(ch, it) }
                        showSources()
                    }
                }
            }
        }
    }

    /** What ran here, for "Your year"; an addon's error clip is no film. */
    private val tallyClock by lazy { repo.tallyClock { current?.takeIf { !playingErrorClip() }?.let { playlistId to isLive() } } }

    // ── A source that stops sending ──

    private val stall = com.fahadali.lumora.player.StallWatch()
    private var stallFor: String? = null
    /** This title's last source had expired: the next pick says so. */
    private var expiredFor: String? = null
    /** It has been ready since its source was set. */
    private var wasReady = false
    private var stallSkips: Pair<String, Int>? = null

    private val stallTick: Runnable = object : Runnable {
        override fun run() {
            val ch = current ?: return
            // Direct links of a film or an episode only: a torrent says how it is doing, live has its own rescue.
            val s = pickedStreams[ch.url]?.takeIf { it.direct } ?: return
            if (!isStremio || isLive() || sourceSetFor != ch.url || binding.error.isVisible) return
            val waiting = player.playWhenReady && !liveScrub.active && !offline() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            val received = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())
            if (stall.tick(android.os.SystemClock.elapsedRealtime(), player.bufferedPosition, received, waiting, firstFrameShown)) moveOn(ch, s)
            else handler.postDelayed(this, 1000)
        }
    }

    /** Titles started again in a row because the player stood still with enough loaded ([PlayerRules.stuckLoaded]). */
    private var stuckTries: Pair<String, Int>? = null

    /** The spinner turns although enough is loaded: the player starts again where it is (same source, same subtitles). */
    private val stuckCheck = Runnable {
        val ch = current ?: return@Runnable
        if (player.playbackState != Player.STATE_BUFFERING || !player.playWhenReady || sourceSetFor != ch.url || liveScrub.active) return@Runnable
        val tries = stuckTries?.takeIf { it.first == ch.url }?.second ?: 0
        if (!PlayerRules.stuckLoaded(player.totalBufferedDuration, tries)) return@Runnable
        stuckTries = ch.url to tries + 1
        com.fahadali.lumora.data.PerfLog.log("player stuck with ${player.totalBufferedDuration} ms loaded: started again")
        player.stop()
        player.prepare()
    }

    /** From nothing: a new source was set, or a playing one ran dry. */
    private fun watchForStall() {
        stall.reset()
        handler.removeCallbacks(stallTick)
        handler.postDelayed(stallTick, 1000)
    }

    /** Nothing came from [s] for too long: the next source, from the same place. After a few in a row, the list. */
    private fun moveOn(ch: ChannelEntity, s: StreamItem) {
        val at = placeNow().takeIf { it > 0 } ?: startedAtMs
        com.fahadali.lumora.data.PerfLog.log("source stalled at ${at ?: 0} ms: the next one")
        player.stop()
        pickedStreams.remove(ch.url)
        markDead(ch, s)
        pendingSeekMs = at?.takeIf { it > 0 }
        val skips = (stallSkips?.takeIf { it.first == ch.url }?.second ?: 0) + 1
        stallSkips = ch.url to skips
        if (skips >= MAX_CLIP_SKIPS) {
            binding.errorText.text = getString(R.string.player_err_video)
            setErrorCaption(null)
            setErrorShown(true, errorActions())
            showSources()
            return
        }
        stallFor = ch.url
        play()
    }

    /** The server's HTTP status behind a playback error (401 / 403 / 404 / 410…), if any. */
    private fun httpCodeOf(error: PlaybackException): Int? =
        generateSequence(error.cause) { it.cause }
            .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()?.responseCode

    /** The error in plain words (it showed ERROR_CODE_* names, and "channel" for films). */
    private fun errorWords(error: PlaybackException): String {
        val http = httpCodeOf(error)
        return when {
            http == 401 || http == 403 -> getString(R.string.player_err_refused)
            http == 404 || http == 410 -> getString(R.string.player_err_gone)
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> getString(R.string.player_err_offline)
            error.errorCode in FORMAT_ERRORS -> getString(R.string.tv_r1_player_err_format)
            isLive() -> getString(R.string.playback_error)
            else -> getString(R.string.player_err_video)
        }
    }

    /** No network at all (airplane mode, cable out): the card says so, and offers only Retry. */
    private fun offline(): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return true
        return !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** "Error 2004 · HTTP 403": the small line under the message (Stream info is hidden on TV). */
    private fun errorCode(error: PlaybackException): String = listOfNotNull(
        getString(R.string.tv_r1_player_err_code, error.errorCode),
        httpCodeOf(error)?.let { getString(R.string.tv_r1_player_err_http, it) },
    ).joinToString("  ·  ")

    private fun setErrorCaption(text: String?) {
        binding.errorCaption.text = text.orEmpty()
        binding.errorCaption.isVisible = !text.isNullOrBlank()
    }

    /**
     * The error card: shown with its [actions] on its pills (in order, the first one focused) and
     * everything else out of its way (controls, loading cover, spinner, pause screen); or put away.
     * The message and its code line are set before ([binding.errorText], [setErrorCaption]).
     */
    private fun setErrorShown(show: Boolean, actions: List<Pair<String, () -> Unit>> = emptyList()) {
        if (!show) {
            binding.error.animate().cancel()
            binding.error.alpha = 1f
            binding.error.isVisible = false
            return
        }
        hideCover(fade = false)
        hidePause()
        handler.removeCallbacks(stallCheck)
        // Before the card is up: setControlsVisible never shows them over it.
        setControlsVisible(false)
        binding.error.isVisible = true
        setSpinner(false)
        // The cards and the info bar step aside (they come back with the stream).
        syncParts()
        // The pills are slots, filled in order: "Other sources, Retry" / "Retry, Try <feed>".
        listOf(binding.btnRetry, binding.btnErrorOther).forEachIndexed { i, b ->
            val action = actions.getOrNull(i)
            b.isVisible = action != null
            if (action != null) {
                b.text = action.first
                b.setOnClickListener { action.second() }
            }
        }
        // A panel already open over it (the Sources sheet): it shows again when that closes.
        binding.error.alpha = if (sheet.isOpen) 0f else 1f
        focusError()
    }

    /** The remote on the card's first pill. Posted: never from inside a focus or layout pass. */
    private fun focusError() {
        binding.error.post {
            if (!binding.error.isVisible || sheet.isOpen) return@post
            if (!binding.errorButtons.hasFocus()) binding.btnRetry.takeIf { it.isVisible }?.requestFocus()
        }
    }

    /**
     * What the card offers. Stremio: other sources first (the sheet also opens by itself after a
     * dead link), then Retry. Live: Retry, then another feed of the same channel (same tvg-id, or
     * its backup), else the next channel. Anything else: Retry.
     */
    private fun errorActions(): List<Pair<String, () -> Unit>> {
        val retry = getString(R.string.retry) to {
            // From where the film was (an error clip's start), not the last saved point.
            val ch = current
            if (ch != null && sourceSetFor == ch.url && !isLive() && pendingSeekMs == null) {
                pendingSeekMs = filmPosition().takeIf { it > 0 }
            }
            play()
        }
        // Offline: only Retry helps (nothing else can be reached either).
        if (offline()) return listOf(retry)
        if (isStremio) return listOf(getString(R.string.player_other_sources) to { showSources() }, retry)
        val ch = current
        if (ch != null && ch.kind == Kind.LIVE && !queueMode) {
            // Not one that already failed since the last switch: it offered the feed that had just
            // failed (and never Next channel) after both feeds of a channel died.
            val feed = rescue.feedsFor(ch, channels, backupChannel).firstOrNull { it.url !in rescueTried }
            return when {
                feed != null -> listOf(retry, getString(R.string.tv_r1_player_try_feed, feed.name) to { switchToFeed(feed) })
                channels.size > 1 -> listOf(retry, getString(R.string.next_channel) to { zap(1) })
                else -> listOf(retry)
            }
        }
        return listOf(retry)
    }

    // ── Live rescue: another feed of a channel that froze or failed ──

    private val rescue by lazy { LiveRescue(settings.prefs) }
    /** Feeds tried since the last switch the user made (a rescue never goes round in circles). */
    private val rescueTried = HashSet<String>()
    private var rescuing = false
    /** The playing channel's backup (looked up when it starts), when it isn't in the list. */
    private var backupChannel: ChannelEntity? = null
    /** 8 s of buffering after it had played: try another feed. */
    private val stallCheck = Runnable { if (player.playbackState == Player.STATE_BUFFERING && isLive()) rescueLive() }
    /** Playing well for a while: every feed may be tried again later. */
    private val forgetTried = Runnable { rescueTried.clear() }

    /** The playlist a channel's settings (its backup) belong to. */
    private fun owner(ch: ChannelEntity): Long = ch.playlistId.takeIf { it > 0 } ?: playlistId.coerceAtLeast(0)

    private fun loadBackup(ch: ChannelEntity) {
        backupChannel = null
        val url = rescue.backup(owner(ch), ch.url) ?: return
        lifecycleScope.launch {
            val b = channels.firstOrNull { it.url == url } ?: repo.channelByUrl(owner(ch), url)
            if (current === ch) backupChannel = b
        }
    }

    /** Moves to another feed of what's playing (true), or there is none left to try (false). */
    private fun rescueLive(): Boolean {
        val ch = current ?: return false
        if (ch.kind != Kind.LIVE || queueMode) return false
        rescueTried += ch.url
        val next = rescue.feedsFor(ch, channels, backupChannel).firstOrNull { it.url !in rescueTried } ?: return false
        rescuing = true
        switchToFeed(next)
        showBanner(getString(R.string.live_switched, next.name), long = true)
        return true
    }

    /** Plays [feed]: from the list, or (a backup kept in another group) put in after this channel. */
    private fun switchToFeed(feed: ChannelEntity) {
        var at = channels.indexOfFirst { it.url == feed.url }
        if (at < 0) {
            channels = channels.toMutableList().apply { add(index + 1, feed) }
            at = index + 1
        }
        jumpTo(at)
    }

    // ── Subtitles and audio in your languages ──

    /** The item whose audio language was already settled (once per video, so a manual pick sticks). */
    private var audioSettledFor: String? = null

    /**
     * Your audio language, strictly: when the video has a track in it, that one plays, even if the
     * file marks another (often a dub) as its default.
     */
    private fun enforceAudioLanguage(tracks: Tracks) {
        val ch = current ?: return
        if (audioSettledFor == ch.url) return
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audio.isEmpty()) return
        audioSettledFor = ch.url
        val want = sessionAudio ?: settings.audioLanguage ?: return
        if (audio.size < 2 && audio.first().length < 2) return
        val playing = audio.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
        if (com.fahadali.lumora.data.Lang.same(playing?.language, want)) return
        for (g in audio) for (i in 0 until g.length) {
            if (g.isTrackSupported(i) && com.fahadali.lumora.data.Lang.same(g.getTrackFormat(i).language, want)) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                    .build()
                return
            }
        }
    }

    /** The item whose subtitles were already looked at (once per video). */
    private var autoSubsFor: String? = null

    /** Chosen in the player this session (Audio / Subtitles panels): the next episode keeps it. */
    private var sessionAudio: String? = null
    private var sessionText: String? = null
    /** Subtitles turned on / off in the player this session (null: as in Settings). */
    private var sessionSubs: Boolean? = null

    private fun textLanguage(): String = sessionText ?: settings.subtitleLanguage

    /**
     * A subtitle choice the USER made (the panel, the CC key): this session follows it, and it is
     * saved as the default (Settings: subtitles on / off, their language), so the next film or show
     * starts the same way. It was this session's only, so English had to be picked on every title.
     * Automatic picks never come through here.
     */
    private fun rememberSubtitles(on: Boolean, language: String? = null) {
        sessionSubs = on
        com.fahadali.lumora.data.Lang.settingsCode(language)?.let { sessionText = it }
        settings.rememberSubtitles(on, language)
    }

    /** Subtitles on, the addons' ones wanted (Settings: subtitles_auto, default on), a Stremio title. */
    private fun wantsAutoSubs(ch: ChannelEntity) = (sessionSubs ?: settings.subtitlesOn) &&
        settings.prefs.getBoolean(KEY_SUBTITLES_AUTO, true) &&
        Stremio.parseKey(ch.url) != null

    /** The addons' subtitles for the title playing (asked once per title, see [play]). */
    private var addonSubs: kotlinx.coroutines.Deferred<List<com.fahadali.lumora.data.stremio.SubtitleItem>>? = null
    private var addonSubsFor: String? = null

    /** The same, held against the file that plays: what was made for exactly it comes first. */
    private val lineUp by lazy {
        com.fahadali.lumora.player.SubtitleLineUp(lifecycleScope, sound.ear, settings.prefs, object : com.fahadali.lumora.player.SubtitleLineUp.Host {
            override fun showing(): String? {
                val ch = current ?: return null
                if (isLive() || sourceSetFor != ch.url || playingErrorClip() || liveScrub.active || C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes) return null
                val id = selectedFormat(C.TRACK_TYPE_TEXT)?.id
                val from = subtitles.sourceOf(id)
                // Made for exactly this file: in step already.
                if (addonSubList.any { it.url == from && it.exact }) return null
                return subtitles.unmoved(id)
            }

            override fun known(id: String): String? {
                val ch = current ?: return null
                val file = pickedStreams[ch.url]?.let { com.fahadali.lumora.data.stremio.WrongVideos.ids(it).first() } ?: ch.url
                return com.fahadali.lumora.player.SubtitleLineUp.word(subtitles.sourceOf(id) ?: return null, ch.url, file)
            }

            override suspend fun lines(id: String) = subtitles.linesOf(id)
            override fun move(id: String, laterMs: Long, scale: Double) = subtitles.lineUp(id, laterMs, scale)
        })
    }

    private val fileSubs by lazy { com.fahadali.lumora.player.FileSubtitles(lifecycleScope, app.http) { stremioRepo } }

    /** A subtitle's name in its list: why it fits this file, else the release it was made for, else the addon it is from. */
    private fun subtitleDetail(s: com.fahadali.lumora.data.stremio.SubtitleItem): String? {
        val why = when (fileSubs.fit(s)) {
            com.fahadali.lumora.data.stremio.SubtitleMatch.Fit.EXACT -> getString(R.string.subs_fit_exact)
            com.fahadali.lumora.data.stremio.SubtitleMatch.Fit.RELEASE -> getString(R.string.subs_fit_release)
            else -> null
        }
        return why ?: com.fahadali.lumora.data.stremio.SubtitleMatch.short(s) ?: s.source
    }

    /** The second subtitle language, over the one that is on. */
    private val second by lazy { TvSecondSubtitles(this, player, binding.playerView, subtitles) }

    private fun loadSecond() {
        val ch = current ?: return
        val type = Stremio.parseKey(ch.url)?.first ?: return
        if (settings.secondSubtitles == null || playingErrorClip() || type == Stremio.TYPE_TV || type == Stremio.TYPE_CHANNEL) return
        startAddonSubs(ch)
        val files = addonSubs?.takeIf { addonSubsFor == ch.url } ?: return
        second.load(ch.url) {
            fileSubs.ranked(try { files.await() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() })
        }
    }

    private fun startAddonSubs(ch: ChannelEntity) {
        if (addonSubsFor == ch.url && addonSubs != null) return
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        addonSubsFor = ch.url
        addonSubs = lifecycleScope.async {
            try {
                stremioRepo.subtitles(type, id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }
    }

    /**
     * The subtitle files that go in with [ch]'s stream: the ones the user added (they survive a
     * source switch and the HLS fallback) and the addons' best match for the subtitle language, if
     * it's back within [AUTO_SUBS_WAIT_MS] (usually long before the source is). Not marked default:
     * [maybeAutoSubtitles] decides at READY, when the video's own tracks are known.
     */
    private suspend fun sideSubtitles(ch: ChannelEntity, target: ChannelEntity): List<androidx.media3.common.MediaItem.SubtitleConfiguration> {
        subtitles.keepFor(ch.url)
        second.title(ch.url)
        val title = Stremio.parseKey(ch.url)
        if (title == null) fileSubs.clear()
        else if (fileSubs.playing(target, pickedStreams[ch.url] ?: lastStream, title.first, title.second, ask = wantsAutoSubs(ch))) subtitles.dropAuto()
        val waiting = addonSubs?.takeIf { addonSubsFor == ch.url }
        if (subtitles.auto == null && waiting != null && wantsAutoSubs(ch)) {
            val want = textLanguage()
            fileSubs.best(waiting, AUTO_SUBS_WAIT_MS) { com.fahadali.lumora.data.Lang.same(it.lang, want) }?.let { best ->
                val (uri, mime) = subtitles.prepared(best.url, best.lang, AUTO_ZIP_WAIT_MS)
                if (current === ch) subtitles.setAuto(
                    subtitles.configFor(uri, best.lang, TvSubtitleController.AUTO + best.lang, default = false, mime = mime), from = best.url,
                )
            }
        }
        return subtitles.configs()
    }

    private fun languageName(lang: String?): String =
        lang?.let { runCatching { Locale.forLanguageTag(it).displayLanguage }.getOrNull()?.takeIf { n -> n.isNotBlank() } ?: it }.orEmpty()

    /**
     * READY, once per video, subtitles on: the video's own track in your language wins (it's timed
     * to this very file); else the addons' one that came in with the stream; else (it wasn't back
     * in time) the best one is added now. Says which when it's the addons'.
     */
    private fun maybeAutoSubtitles() {
        val ch = current ?: return
        if (autoSubsFor == ch.url) return
        autoSubsFor = ch.url
        if (!wantsAutoSubs(ch)) return
        val want = textLanguage()
        fun same(lang: String?) = com.fahadali.lumora.data.Lang.same(lang, want)
        val text = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        fun idOf(g: Tracks.Group, i: Int) = g.getTrackFormat(i).id.orEmpty()
        fun find(test: (Tracks.Group, Int) -> Boolean) =
            text.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { i -> test(g, i) }?.let { g to it } }
        val own = find { g, i ->
            TvSubtitleController.AUTO !in idOf(g, i) && TvSubtitleController.SIDELOADED !in idOf(g, i) && same(g.getTrackFormat(i).language)
        }
        val auto = find { g, i -> TvSubtitleController.AUTO in idOf(g, i) }
        fun select(t: Pair<Tracks.Group, Int>) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(t.first.mediaTrackGroup, t.second))
                .build()
        }
        when {
            own != null -> if (auto != null && auto.first.isTrackSelected(auto.second)) select(own)
            auto != null -> {
                if (!auto.first.isTrackSelected(auto.second)) select(auto)
                showBanner(getString(R.string.subs_auto_loaded, languageName(auto.first.getTrackFormat(auto.second).language)))
            }
            else -> lifecycleScope.launch {
                val (type, id) = Stremio.parseKey(ch.url) ?: return@launch
                val subs = try {
                    addonSubs?.takeIf { addonSubsFor == ch.url }?.await() ?: stremioRepo.subtitles(type, id)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
                if (current !== ch || sourceSetFor != ch.url) return@launch
                val best = fileSubs.ranked(subs).firstOrNull { same(it.lang) } ?: return@launch
                subtitles.attach(android.net.Uri.parse(best.url), best.lang, quiet = true)
                showBanner(getString(R.string.subs_auto_loaded, languageName(best.lang)))
            }
        }
    }

    // ── Controls ────────────────────────────────────────────────────────────────

    private fun setupControls() {
        binding.btnPlayPause.setOnClickListener {
            togglePlayPause()
            scheduleHide()
        }
        // The error card's pills: TV pills (white when the remote is on them); setErrorShown fills them.
        com.fahadali.lumora.tv.TvFocus.pill(binding.btnRetry)
        com.fahadali.lumora.tv.TvFocus.pill(binding.btnErrorOther)
        binding.btnRetry.setOnClickListener { play() }
        binding.seekBar.max = 1000
        // The remote on the seek bar (T40): Left / Right move the scrub marker, drawn on the bar
        // itself (one seek after the keys, or at once on OK); OK without a marker pauses / plays.
        binding.seekBar.setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (e.repeatCount == 0) {
                        if (scrubber.isActive) scrubber.commit() else togglePlayPause()
                    }
                    scheduleHide()
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (player.duration <= 0 || isLive()) return@setOnKeyListener false
                    scrubber.nudge(code == KeyEvent.KEYCODE_DPAD_RIGHT, e.repeatCount, settings.seekStepMs)
                    updateProgress()
                    scheduleHide()
                    true
                }
                else -> false
            }
        }
        setupTvControls()
        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) binding.position.text = formatTime(player.duration * progress / 1000)
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                userSeeking = true
                handler.removeCallbacks(hideControls)
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                userSeeking = false
                player.seekTo(player.duration * bar.progress / 1000)
                scheduleHide()
            }
        })
        // The line under the seek bar says its keys while the remote is on it; the pills say their
        // own names. Text only: focus is never moved from here.
        binding.root.viewTreeObserver.addOnGlobalFocusChangeListener { _, now -> updateHint(now) }
        // TV safe area (TVs crop and round the outer edge of the picture): Android TV's 48dp sides,
        // 27dp top / bottom, on the top and bottom bars themselves (activity_tv_player.xml), so the
        // scrims behind them still reach the screen's edges.
    }

    /** The seek bar's keys while the remote is on it ("+2:30 · OK jumps there" while moving the marker). */
    private fun updateHint(focused: View?) {
        if (!::binding.isInitialized) return
        val target = if (partsReady()) scrubber.targetMs else null
        binding.tvButtonHint.text = when {
            focused !== binding.seekBar -> ""
            target != null -> getString(R.string.tv_r3pl_scrub_hint, listOfNotNull(TvPlayerRules.delta(target - placeNow()), chapterAt(target)).joinToString(" · "))
            else -> listOfNotNull(chapterAt(placeNow()), getString(R.string.tv_r3pl_seek_hint)).joinToString(" · ")
        }
    }

    // ── The controls' row (T50): play / pause, then the labelled pills ──

    /** The pills shown now, in order (their views carry their Action as tag). */
    private var shownActions: List<TvPlayerActions.Action> = emptyList()
    /** The icon each pill has now (set only when it changes). */
    private val pillIcons = HashMap<TvPlayerActions.Action, Int>()

    /** What the row offers for what is playing (TvPlayerActions.order decides; at most seven stops). */
    private fun currentActions(): List<TvPlayerActions.Action> {
        val ch = current ?: return listOf(TvPlayerActions.Action.MORE)
        val live = liveChannel()
        val last = lastChannel
        return TvPlayerActions.order(
            live = live,
            series = queueMode && channels.size > 1 && isEpisode(ch),
            hasNext = queueMode && index < channels.lastIndex,
            stremio = isStremio,
            hasLast = live && last != null && last.url != ch.url,
            favourite = live && playlistId >= 0 && ch.id > 0,
            channels = live && (playlistId >= 0 || channels.size > 1),
            behind = live && behindLive() != null,
        )
    }

    private fun pillLabel(a: TvPlayerActions.Action): String = when (a) {
        TvPlayerActions.Action.EPISODES -> getString(R.string.tv_r3pp_episodes)
        TvPlayerActions.Action.NEXT_EPISODE -> getString(R.string.next_episode)
        TvPlayerActions.Action.AUDIO_SUBS -> getString(R.string.tv_r3pnl_audio_subs)
        TvPlayerActions.Action.SOURCES -> getString(R.string.sources)
        TvPlayerActions.Action.CHANNELS -> getString(R.string.channels)
        TvPlayerActions.Action.BACK_TO_LIVE -> getString(R.string.back_to_live) + "  " + behindLive().orEmpty()
        TvPlayerActions.Action.LAST_CHANNEL -> getString(R.string.last_channel, lastChannel?.name.orEmpty())
        TvPlayerActions.Action.FAVOURITE -> getString(if (favouriteOn == true) R.string.tv_r3pl_unfavourite else R.string.tv_r3pl_favourite)
        TvPlayerActions.Action.MORE -> getString(R.string.tv_r3pl_more)
    }

    @DrawableRes
    private fun pillIcon(a: TvPlayerActions.Action): Int = when (a) {
        TvPlayerActions.Action.EPISODES -> R.drawable.tv_ic_list
        TvPlayerActions.Action.NEXT_EPISODE -> R.drawable.ic_skip_next
        TvPlayerActions.Action.AUDIO_SUBS -> R.drawable.tv_ic_subtitles
        TvPlayerActions.Action.SOURCES -> R.drawable.tv_ic_sources
        TvPlayerActions.Action.CHANNELS -> R.drawable.tv_ic_list
        TvPlayerActions.Action.BACK_TO_LIVE -> R.drawable.tv_ic_live
        TvPlayerActions.Action.LAST_CHANNEL -> R.drawable.tv_ic_swap
        TvPlayerActions.Action.FAVOURITE -> if (favouriteOn == true) R.drawable.tv_ic_favourite else R.drawable.tv_ic_favourite_off
        TvPlayerActions.Action.MORE -> R.drawable.tv_ic_more
    }

    /**
     * A labelled pill (Netflix TV): icon + words always shown, translucent at rest, white with dark
     * words when the remote is on it (TvFocus.pill). 48dp tall, 15sp; "Back to …" is capped so the row
     * always fits the TV's safe area.
     */
    private fun actionPill(a: TvPlayerActions.Action): android.widget.TextView = android.widget.TextView(this).apply {
        tag = a
        textSize = 15f
        typeface = TV_BOLD
        gravity = android.view.Gravity.CENTER_VERTICAL
        includeFontPadding = false
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(dp(16), 0, dp(20), 0)
        compoundDrawablePadding = dp(8)
        if (a == TvPlayerActions.Action.LAST_CHANNEL) maxWidth = dp(LAST_PILL_MAX_DP)
        com.fahadali.lumora.tv.TvFocus.pill(this)
        setOnClickListener {
            handler.removeCallbacks(hideControls)
            onAction(a)
        }
        // Held: subtitles off and on again, without the panel.
        if (a == TvPlayerActions.Action.AUDIO_SUBS) setOnLongClickListener {
            toggleCaptions()
            scheduleHide()
            true
        }
        pillIcons.remove(a)
        bindPill(this, a)
    }

    /** The pill's words and icon as they read now (in place: a rebind never takes its focus). */
    private fun bindPill(v: android.widget.TextView, a: TvPlayerActions.Action) {
        val label = pillLabel(a)
        if (!android.text.TextUtils.equals(v.text, label)) {
            v.text = label
            v.contentDescription = label
        }
        val icon = pillIcon(a)
        if (pillIcons[a] != icon) {
            pillIcons[a] = icon
            val d = androidx.core.content.ContextCompat.getDrawable(this, icon)?.mutate()
            d?.setBounds(0, 0, dp(20), dp(20))
            // The pill's tint (white, dark when focused) applies to it.
            v.setCompoundDrawablesRelative(d, null, null, null)
        }
    }

    /**
     * The row for what is playing: rebuilt only when its pills change (a rebind otherwise, in place).
     * A rebuild under the remote gives focus back to the same pill (by its action), else play / pause.
     */
    private fun updateActions() {
        if (!::binding.isInitialized) return
        val actions = currentActions()
        val row = binding.actionRow
        if (actions == shownActions && row.childCount == actions.size) {
            for (i in 0 until row.childCount) (row.getChildAt(i) as? android.widget.TextView)?.let { bindPill(it, actions[i]) }
            return
        }
        val hadFocus = row.hasFocus()
        val focused = row.findFocus()?.tag as? TvPlayerActions.Action
        row.removeAllViews()
        pillIcons.clear()
        actions.forEach { a ->
            row.addView(actionPill(a), android.widget.LinearLayout.LayoutParams(-2, dp(PILL_H_DP)).apply { marginStart = dp(PILL_GAP_DP) })
        }
        shownActions = actions
        if (hadFocus) {
            val keep = TvPlayerActions.refocus(focused, actions)
            (keep?.let(::pillView) ?: binding.btnPlayPause).requestFocus()
        }
    }

    /** The pill for [a] in the row now (null: not offered). */
    private fun pillView(a: TvPlayerActions.Action): View? = binding.actionRow.findViewWithTag(a)

    private fun onAction(a: TvPlayerActions.Action) {
        when (a) {
            TvPlayerActions.Action.EPISODES -> openEpisodes(a)
            TvPlayerActions.Action.NEXT_EPISODE -> zap(1)
            TvPlayerActions.Action.AUDIO_SUBS -> openTracks(a)
            TvPlayerActions.Action.SOURCES -> showSources()
            TvPlayerActions.Action.CHANNELS -> openChannels(a)
            TvPlayerActions.Action.BACK_TO_LIVE -> {
                liveHold.toLive()
                player.seekToDefaultPosition()
                player.play()
            }
            TvPlayerActions.Action.LAST_CHANNEL -> backToLast()
            TvPlayerActions.Action.FAVOURITE -> toggleFavourite()
            TvPlayerActions.Action.MORE -> showMore()
        }
    }

    /** More: the rarely used things, each with what it is set to now. Each opens its own list in the same panel. */
    /** [from]: the one of its menus Back came from. */
    private fun showMore(from: TvPlayerActions.MoreItem? = null) {
        val cast = com.fahadali.lumora.player.cast.Casting.context(this) != null
        val items = TvPlayerActions.more(live = isLive(), cast = cast, page = titlePage() != null, chapters = chapters.isNotEmpty(), source = current?.let { pickedStreams[it.url] } != null)
        sheet.menu(getString(R.string.tv_r3pl_more), items.map(::moreChoice), start = items.indexOf(from).coerceAtLeast(0)) { i ->
            when (items[i]) {
                TvPlayerActions.MoreItem.CHAPTERS -> showChapters()
                TvPlayerActions.MoreItem.QUALITY -> showQuality()
                TvPlayerActions.MoreItem.SOUND -> showSound()
                TvPlayerActions.MoreItem.DETAILS -> titlePage()?.let { com.fahadali.lumora.tv.TvNav.open(this, it); finish() }
                TvPlayerActions.MoreItem.SPEED -> showSpeed()
                TvPlayerActions.MoreItem.PICTURE_SHAPE -> showPictureShape()
                TvPlayerActions.MoreItem.SLEEP_TIMER -> showSleepTimer()
                TvPlayerActions.MoreItem.STREAM_INFO -> showStreamInfo(back = { showMore(TvPlayerActions.MoreItem.STREAM_INFO) })
                TvPlayerActions.MoreItem.WRONG_VIDEO -> wrongVideo()
                TvPlayerActions.MoreItem.CAST -> showCastPanel()
            }
        }
    }

    /** What plays is another film or episode: hidden for this title from now on, and the other sources to pick from. */
    private fun wrongVideo() {
        val ch = current ?: return
        val s = pickedStreams[ch.url] ?: return
        stremioRepo.setWrong(ch.url, s, true)
        deadSources += s.key()
        showSources()
        showBanner(getString(R.string.wrong_video_done))
    }

    private fun moreChoice(m: TvPlayerActions.MoreItem): TvPlayerSheet.Choice = when (m) {
        TvPlayerActions.MoreItem.CHAPTERS -> TvPlayerSheet.Choice(getString(R.string.chapters), chapterAt(placeNow()), R.drawable.tv_ic_list)
        TvPlayerActions.MoreItem.QUALITY -> {
            val playing = player.videoFormat?.let { qualityName(it.width, it.height) }.orEmpty()
            val auto = !player.trackSelectionParameters.overrides.keys.any { it.type == C.TRACK_TYPE_VIDEO }
            TvPlayerSheet.Choice(getString(R.string.quality), if (auto) getString(R.string.quality_auto, playing).trim() else playing, R.drawable.tv_ic_quality)
        }
        TvPlayerActions.MoreItem.SPEED ->
            TvPlayerSheet.Choice(getString(R.string.playback_speed), getString(R.string.tv_r3pl_speed, TvPlayerActions.speedText(player.playbackParameters.speed)), R.drawable.tv_ic_speed)
        TvPlayerActions.MoreItem.PICTURE_SHAPE ->
            TvPlayerSheet.Choice(getString(R.string.tv_r3pl_picture_shape), getString(AspectMode.from(resizeModeIndex).label), R.drawable.tv_ic_aspect)
        TvPlayerActions.MoreItem.SLEEP_TIMER -> TvPlayerSheet.Choice(
            getString(R.string.sleep_timer),
            sleepAt?.let { getString(R.string.tv_r3pp_min_left, TvPlayerRules.minutesLeft(it - System.currentTimeMillis())) } ?: getString(R.string.off),
            R.drawable.tv_ic_sleep,
        )
        TvPlayerActions.MoreItem.SOUND -> TvPlayerSheet.Choice(getString(R.string.pref_even_sound), soundName(evenSound.mode), R.drawable.tv_ic_volume)
        TvPlayerActions.MoreItem.DETAILS -> TvPlayerSheet.Choice(getString(R.string.action_details), icon = R.drawable.tv_ic_info)
        TvPlayerActions.MoreItem.STREAM_INFO -> TvPlayerSheet.Choice(getString(R.string.stream_info), icon = R.drawable.tv_ic_video_file)
        TvPlayerActions.MoreItem.WRONG_VIDEO -> TvPlayerSheet.Choice(getString(R.string.wrong_video), icon = R.drawable.tv_ic_close)
        TvPlayerActions.MoreItem.CAST -> TvPlayerSheet.Choice(castConnectedTo()?.let { getString(R.string.casting_to, it) } ?: getString(R.string.cast), icon = R.drawable.tv_ic_cast)
    }

    private fun soundName(m: com.fahadali.lumora.player.EvenSound.Mode): String = getString(when (m) {
        com.fahadali.lumora.player.EvenSound.Mode.DIALOGUE -> R.string.sound_dialogue
        com.fahadali.lumora.player.EvenSound.Mode.NIGHT -> R.string.sound_night
        // Auto tells a phone's speaker from headphones: a TV is neither.
        else -> R.string.sound_off
    })

    /** More › Even sound: voices up, or loud scenes calmer at night; for live TV also every channel as loud as the next. */
    private fun showSound() {
        val modes = listOf(com.fahadali.lumora.player.EvenSound.Mode.OFF, com.fahadali.lumora.player.EvenSound.Mode.DIALOGUE, com.fahadali.lumora.player.EvenSound.Mode.NIGHT)
        val words = listOf(R.string.sound_off_detail, R.string.sound_dialogue_detail, R.string.sound_night_detail)
        val level = getString(R.string.sound_level)
        val rows = modes.mapIndexed { i, m -> TvPlayerSheet.Choice(soundName(m), getString(words[i])) } +
            (if (isLive()) listOf(
                TvPlayerSheet.Choice(level, getString(if (evenSound.levelChannels) R.string.tv_on else R.string.tv_off)),
                TvPlayerSheet.Choice(getString(R.string.other_sound), otherSound.channel?.let { "${com.fahadali.lumora.ui.common.Titles.clean(it.name)} \u00B7 ${otherSound.offsetLabel()}" }),
            ) else emptyList())
        sheet.menu(getString(R.string.pref_even_sound), rows, modes.indexOf(evenSound.mode).coerceAtLeast(0), back = { showMore(TvPlayerActions.MoreItem.SOUND) }) { i ->
            val m = modes.getOrNull(i)
            if (m != null) {
                evenSound.mode = m
                showBanner(getString(R.string.sound_now, soundName(m)))
            } else if (i > modes.size) {
                if (otherSound.channel == null) pickOtherSound() else showOtherSound()
            } else {
                evenSound.levelChannels = !evenSound.levelChannels
                showBanner(getString(if (evenSound.levelChannels) R.string.sound_level_now_on else R.string.sound_level_now_off))
            }
        }
    }

    // ── This channel's picture with another one's sound (the phone's OtherSound) ──

    private val otherSound by lazy {
        com.fahadali.lumora.player.OtherSound(this, sources, player) { ch ->
            showBanner(getString(R.string.other_sound_lost, com.fahadali.lumora.ui.common.Titles.clean(ch.name)))
        }
    }

    /** The channel whose picture has another one's sound. */
    private var otherSoundFor: String? = null

    /** The channel list is open to pick a sound, not a picture. */
    private var pickingSound = false

    private fun pickOtherSound() {
        if (!openChannels(null)) return
        pickingSound = true
        drawer.heading(getString(R.string.other_sound_pick))
    }

    private fun soundPicked(ch: ChannelEntity?) {
        pickingSound = false
        val playing = current ?: return
        if (ch == null) return
        if (ch.url == playing.url) return otherSound.stop()
        otherSoundFor = playing.url
        otherSound.start(ch, playlistUserAgent)
        // The list closes first; its timing takes its place.
        handler.post { if (otherSound.channel === ch) showOtherSound() }
    }

    /** Its timing against the picture, step by step with OK, and the way back. */
    private fun showOtherSound(at: Int = 0) {
        val ch = otherSound.channel ?: return
        val steps = listOf(200L, 1_000L, -200L, -1_000L)
        val rows = steps.map { ms ->
            TvPlayerSheet.Choice(getString(if (ms > 0) R.string.tv_other_sound_later else R.string.tv_other_sound_earlier, "%.1f".format(kotlin.math.abs(ms) / 1000f)), if (steps.indexOf(ms) == at) otherSound.offsetLabel() else null)
        } + TvPlayerSheet.Choice(getString(R.string.other_sound_off))
        sheet.menu(getString(R.string.other_sound_of, com.fahadali.lumora.ui.common.Titles.clean(ch.name)), rows, start = at) { i ->
            val ms = steps.getOrNull(i)
            if (ms == null) otherSound.stop() else {
                otherSound.moveBy(ms)
                showOtherSound(i)
            }
        }
    }

    /** The page of the title playing (an episode's show's); null: it has none here. */
    private fun titlePage(): ChannelEntity? {
        val ch = current ?: return null
        val (type, id) = Stremio.parseKey(ch.url) ?: return null
        if (type != Stremio.TYPE_MOVIE && type != Stremio.TYPE_SERIES) return null
        val series = type == Stremio.TYPE_SERIES
        return ChannelEntity(
            id = -1, playlistId = playlistId, position = 0, name = ch.name, groupTitle = "", logo = ch.logo,
            url = Stremio.key(type, if (series) Stremio.showIdOf(id) else id), kind = if (series) Kind.SERIES else Kind.MOVIE,
        )
    }

    /** More › Picture shape: every shape (Fit, Zoom, Stretch, 16:9, 4:3), the one in use ticked. */
    private fun showPictureShape() {
        val modes = AspectMode.entries
        sheet.list(getString(R.string.tv_r3pl_picture_shape), modes.map { getString(it.label) }, resizeModeIndex, back = { showMore(TvPlayerActions.MoreItem.PICTURE_SHAPE) }) { i ->
            resizeModeIndex = i
            applyAspect()
            showBanner(getString(modes[i].label))
        }
    }

    /** Live TV's Favourite / Unfavourite pill: flipped at once, stored behind. */
    private fun toggleFavourite() {
        val ch = current ?: return
        if (playlistId < 0 || ch.id <= 0) return
        val on = favouriteOn != true
        favouriteOn = on
        updateActions()
        com.fahadali.lumora.ui.common.Hud.show(this, if (on) R.string.tv_r3pnl_added_favourite else R.string.tv_r3pnl_removed_favourite)
        lifecycleScope.launch { repo.setFavorite(owner(ch), ch.url, on, ch) }
    }

    /** Whether the playing channel is a favourite (the pill's words). */
    private fun loadFavourite(ch: ChannelEntity) {
        if (playlistId < 0 || ch.id <= 0) return
        lifecycleScope.launch {
            val fav = try {
                repo.isFavorite(owner(ch), ch.url)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            if (current !== ch) return@launch
            favouriteOn = fav
            updateActions()
        }
    }

    /** "Back to <channel>" (and the remote's LAST key): the channel watched before this one. */
    private fun backToLast() {
        val last = lastChannel ?: return
        if (last.url == current?.url) return
        val at = channels.indexOfFirst { it.url == last.url }
        // Picked from another group meanwhile: it comes back after this one.
        if (at >= 0) jumpTo(at) else switchToFeed(last)
    }

    /** Pausing live TV (LiveHold): a TV has little room of its own, so it may take half of what is free. */
    private val liveHold by lazy { com.fahadali.lumora.player.LiveHold(java.io.File(cacheDir, "live-hold"), share = 2, unmetered = ::unmetered).apply { clean() } }

    private fun unmetered() = getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == false

    /** Paused or playing again, by whatever did it; not on a metered network. */
    private fun holdLive(paused: Boolean) {
        if (!isLive() || !liveHold.possible) return
        if (!paused) return liveHold.release()
        if (unmetered() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) liveHold.hold()
    }

    /** How far behind live the channel is played ("−3:20"); null: live. */
    private fun behindLive(): String? = liveHold.behindMs.takeIf { liveHold.possible && it >= 5_000 }
        ?.let { "\u2212" + android.text.format.DateUtils.formatElapsedTime(it / 1000) }

    private fun togglePlayPause() {
        // Nothing of this item in the player yet (a source being found: play() emptied it, or the
        // loading cover stopped the old one): never prepare that. An empty player reaches ENDED at
        // once, which ticked the next episode watched and rolled on.
        if (sourceSetFor != current?.url || (coverFor != null && !coverMedia)) return
        val state = player.playbackState
        // playWhenReady, not isPlaying: a stream stuck buffering is still "playing" as far as the
        // user is concerned (isPlaying is false there, so OK started it again instead of pausing).
        if (player.playWhenReady && state != Player.STATE_IDLE && state != Player.STATE_ENDED) {
            player.pause()
        } else {
            if (state == Player.STATE_IDLE) player.prepare()
            // Resuming a paused live stream should jump back to the live edge, unless it went on coming in (LiveHold).
            if (isLive() && !liveHold.held) {
                liveHold.toLive()
                player.seekToDefaultPosition()
            }
            player.play()
        }
    }

    /** Movies / episodes are never live (even before anything has loaded); channels go by the stream. */
    private fun isLive(): Boolean {
        val ch = current
        if (queueMode || (ch != null && ch.kind != Kind.LIVE)) return false
        return player.isCurrentMediaItemLive || !player.isCurrentMediaItemSeekable || player.duration == C.TIME_UNSET
    }

    /** The controls are up (or coming up); false as soon as they start to go. */
    private var controlsShown = false

    /**
     * Controls in / out, cheaply (TV GPUs pay ~10 ms per full-screen layer): the full-screen
     * container is never faded. Its two shades (a bottom band and the clock's corner) fade straight
     * (no overlapping-rendering layer), and only the top and bottom bars fade and slide, each on a
     * hardware layer for the 180 ms. One fade, no stagger, no overshoot.
     */
    private fun setControlsVisible(visible: Boolean) {
        // Never over the loading cover or the error card (their own pills have the remote), nor under
        // a panel or a card that holds the remote.
        val show = visible && !isInPip() && coverFor == null && !binding.error.isVisible && !focusOverlayOpen()
        // Audio-only artwork steps back while the controls are up (they share the centre).
        if (audioCard.isVisible) audioCard.animate().alpha(if (show) 0.18f else 1f).setDuration(CONTROLS_FADE_MS).start()
        val c = binding.controls
        val dp = resources.displayMetrics.density
        val scrims = listOf(binding.controlsScrim, binding.controlsScrimTop)
        val bars = listOf(binding.topBar, binding.bottomArea).onEach { it.fadesWhole() }
        if (show && !controlsShown) {
            controlsShown = true
            if (!c.isVisible) {
                scrims.forEach { it.alpha = 0f }
                bars.forEach { it.alpha = 0f }
                binding.topBar.translationY = -12 * dp
                binding.bottomArea.translationY = 24 * dp
                c.isVisible = true
            }
            // From wherever they are (also a hide caught half way).
            scrims.forEach { it.animate().cancel(); it.animate().alpha(1f).setDuration(CONTROLS_FADE_MS).start() }
            bars.forEach {
                it.animate().cancel()
                it.animate().alpha(1f).translationY(0f).setDuration(CONTROLS_FADE_MS)
                    .setInterpolator(com.fahadali.lumora.ui.common.Motion.DECELERATE).withLayer().start()
            }
        } else if (!show && controlsShown) {
            controlsShown = false
            scrims.forEach { it.animate().cancel(); it.animate().alpha(0f).setDuration(CONTROLS_FADE_MS).start() }
            binding.topBar.animate().cancel()
            binding.topBar.animate().alpha(0f).translationY(-8 * dp).setDuration(CONTROLS_FADE_MS)
                .setInterpolator(com.fahadali.lumora.ui.common.Motion.ACCELERATE).withLayer().start()
            binding.bottomArea.animate().cancel()
            binding.bottomArea.animate().alpha(0f).translationY(16 * dp).setDuration(CONTROLS_FADE_MS)
                .setInterpolator(com.fahadali.lumora.ui.common.Motion.ACCELERATE).withLayer()
                .withEndAction {
                    if (controlsShown) return@withEndAction
                    c.isVisible = false
                    binding.topBar.translationY = 0f
                    binding.bottomArea.translationY = 0f
                }.start()
        }
        // Above the whole bottom area (the seek row and the buttons), whatever its height.
        subtitles.liftForControls(show, binding.bottomArea.height.takeIf { it > 0 } ?: dp(170))
        if (partsReady()) {
            // The marker is drawn on the seek bar while they are up; the cards rise over the row; the
            // info bar would sit under the row.
            scrubber.showsStrip = !show
            val lift = if (show) controlsLiftPx() else 0
            nextCard.setControlsShown(show, lift)
            skipPill.setControlsShown(show, lift)
            if (show) infoBar.hide()
        }
        handler.removeCallbacks(progressTick)
        if (show) {
            handler.post(progressTick)
            scheduleHide()
        }
    }

    /** The shades behind the clocks and under the pause text: soft corners, no hard edges. */
    private fun setupScrims() {
        // The band behind the header (logo, its line, the badges, the clock): one 176dp gradient
        // along the top, never the screen (TV GPUs pay per full-screen layer). It and the bottom band
        // never overlap.
        binding.controlsScrimTop.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xB3000000.toInt(), 0x66000000, 0x00000000),
        )
        binding.pauseScrimTop.background = CornerShade(right = true, bottom = false, strength = 0.62f)
        // Under the pause screen's text: from the bottom-left corner, reaching past the text block.
        binding.pausePlate.background = CornerShade(right = false, bottom = true, strength = 0.82f, reachX = 1.25f, reachY = 1.35f)
        // Their alpha is animated: drawn straight with it, no offscreen layer per frame.
        listOf(binding.controlsScrim, binding.controlsScrimTop, binding.pausePlate, binding.pauseScrimTop)
            .forEach { it.forceHasOverlappingRendering(false) }
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, if (player.isPlaying) CONTROLS_TIMEOUT_MS else PAUSED_CONTROLS_TIMEOUT_MS)
    }

    /**
     * The play / pause circle lights up white when the remote is on it (the pills do the same, see
     * [actionPill]); the seek bar thickens (Left / Right then move the marker).
     */
    private fun setupTvControls() {
        tvButton(binding.btnPlayPause)
        listOf(binding.title, binding.tvClock, binding.pauseTitle).forEach { it.typeface = com.fahadali.lumora.tv.TV_TITLE }
        com.fahadali.lumora.tv.TvLight.follow(binding.seekBar) {
            binding.seekBar.progressTintList = android.content.res.ColorStateList.valueOf(com.fahadali.lumora.tv.TvLight.accent)
        }
        binding.seekBar.setOnFocusChangeListener { v, has ->
            v.animate().scaleY(if (has) 1.8f else 1f).setDuration(150).start()
        }
    }

    /** Round control: a faint circle at rest (so it reads as a button), solid white with a dark icon when focused. */
    private fun tvButton(v: android.view.View) {
        // No zoom: the focused circle stays inside its own bounds and is never clipped by the row.
        if (v.background == null) v.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(0x24FFFFFF)
        }
        com.fahadali.lumora.tv.TvHalo.attach(v, dp(28).toFloat(), dp(16).toFloat())
        com.fahadali.lumora.tv.RemoteFocus.button(v, scale = 1f) { has -> com.fahadali.lumora.tv.TvHalo.light(v, if (has) 1f else 0f) }
    }

    // ── Clock, "ends at", and the pause screen (NuvioTV) ──

    private val clockFormat by lazy { android.text.format.DateFormat.getTimeFormat(this) }

    private fun updateClock() {
        val now = System.currentTimeMillis()
        binding.tvClock.text = clockFormat.format(java.util.Date(now))
        val left = player.duration - placeNow()
        binding.tvEndsAt.text = if (!isLive() && player.duration > 0 && left > 0) {
            getString(R.string.tv_ends_at, clockFormat.format(java.util.Date(now + (left / player.playbackParameters.speed).toLong())))
        } else ""
    }

    private var pauseJob: kotlinx.coroutines.Job? = null

    /** The pause screen is up (or coming up); false as soon as it starts to go. */
    private var pauseShown = false

    /** Paused and nothing else on screen: what this is (logo / name, episode, synopsis) and the time. */
    private fun showPause() {
        if (pauseShown || player.playWhenReady || isLive() || coverFor != null || binding.error.isVisible) return
        // Not behind a panel, a card or a held start ("Are you still watching?" is up).
        if (focusOverlayOpen() || holdFor != null) return
        val ch = current ?: return
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        // An episode leads with its show, then "S1 E3 · Pilot"; a film with its name and its line
        // ("2019 · 2h 1m · Drama", filled in below from the title's meta).
        val heading = currentHeading()
        val showName = heading?.show?.let { com.fahadali.lumora.ui.common.Titles.clean(it) }
        binding.pauseTitle.text = showName ?: com.fahadali.lumora.ui.common.Titles.clean(item?.title ?: ch.name)
        binding.pauseEpisode.text = heading?.let { episodeCode(it.season, it.episode, it.title) }.orEmpty()
        binding.pauseEpisode.isVisible = heading != null
        // A Stremio film's queue line can be the source picked on its page (old rows saved one): its
        // meta line comes from the title's meta below instead.
        val stremioFilm = Stremio.parseKey(ch.url)?.first == Stremio.TYPE_MOVIE
        val sub = if (heading != null || stremioFilm) "" else (item?.subtitle ?: ch.groupTitle)
        binding.pauseMeta.text = sub
        binding.pauseMeta.isVisible = sub.isNotBlank()
        binding.pauseDesc.text = ""
        binding.pauseCast.isVisible = false
        binding.pauseLogo.isVisible = false
        binding.pauseTitle.isVisible = true
        binding.pauseClock.text = clockFormat.format(java.util.Date())
        // The same split as the controls: shades fade straight, the text fades as one block on a
        // layer; the full-screen container itself is never faded.
        pauseShown = true
        val parts = listOf(binding.pausePlate, binding.pauseScrimTop, binding.pauseClock, binding.pauseInfo)
        if (!binding.tvPause.isVisible) {
            parts.forEach { it.alpha = 0f }
            binding.tvPause.isVisible = true
        }
        parts.forEach { v ->
            v.animate().cancel()
            v.animate().alpha(1f).setDuration(PAUSE_FADE_MS).apply { if (v === binding.pauseInfo) withLayer() }.start()
        }
        pauseJob?.cancel()
        pauseJob = lifecycleScope.launch {
            val ch = metaChannel() ?: return@launch
            val info = com.fahadali.lumora.tv.TvMeta.of(this@TvPlayerActivity, ch) ?: return@launch
            binding.pauseDesc.text = info.description.orEmpty()
            val meta = listOfNotNull(info.year, info.runtime.takeIf { showName == null }, info.genres.firstOrNull()).joinToString("  ·  ")
            if (meta.isNotBlank() && showName == null) {
                binding.pauseMeta.text = meta
                binding.pauseMeta.isVisible = true
            }
            info.logo?.let { url ->
                binding.pauseLogo.load(url) {
                    size(1280, 480)
                    scale(coil3.size.Scale.FIT)
                    precision(coil3.size.Precision.INEXACT)
                    listener(onSuccess = { _, _ ->
                        binding.pauseLogo.isVisible = true
                        binding.pauseLogo.alpha = 0f
                        binding.pauseLogo.animate().alpha(1f).setDuration(260).start()
                        binding.pauseTitle.isVisible = false
                    })
                }
            }
            // Who that is on the screen: the question a paused film gets asked most.
            val (type, id) = Stremio.parseKey(ch.url) ?: return@launch
            val names = app.stremioFor(ch.playlistId).meta(type, id, saved = true)?.cast.orEmpty()
                .map(com.fahadali.lumora.ui.details.PersonRows::clean).filter { it.isNotEmpty() }.distinct().take(PAUSE_CAST)
            if (names.isEmpty()) return@launch
            binding.pauseCast.text = getString(R.string.cast_label) + "   " + names.joinToString("  ·  ")
            binding.pauseCast.isVisible = true
        }
    }

    private fun hidePause() {
        pauseJob?.cancel()
        if (!pauseShown) return
        pauseShown = false
        val parts = listOf(binding.pausePlate, binding.pauseScrimTop, binding.pauseClock, binding.pauseInfo)
        parts.forEach { v ->
            v.animate().cancel()
            v.animate().alpha(0f).setDuration(PAUSE_FADE_MS).apply { if (v === binding.pauseInfo) withLayer() }
                .apply { if (v === binding.pauseInfo) withEndAction { if (!pauseShown) binding.tvPause.isVisible = false } }
                .start()
        }
    }

    /** The title behind what is playing, for its artwork and synopsis (an episode -> its series). */
    private suspend fun metaChannel(): ChannelEntity? {
        val ch = current ?: return null
        val key = com.fahadali.lumora.data.stremio.Stremio.parseKey(ch.url)
        if (key != null) {
            val (type, id) = key
            val series = type == com.fahadali.lumora.data.stremio.Stremio.TYPE_SERIES
            return ChannelEntity(
                id = -1, playlistId = playlistId, position = 0, name = ch.name, groupTitle = "",
                url = com.fahadali.lumora.data.stremio.Stremio.key(type, titleIdOf(type, id)),
                kind = if (series) Kind.SERIES else Kind.MOVIE,
            )
        }
        val details = queueItems.getOrNull(index)?.detailsChannelId ?: return ch.takeIf { it.streamId != null }
        return repo.getChannel(details)
    }

    /** A Stremio id's title part: "tt123:1:2" -> "tt123", "tmdb:1399:1:2" -> "tmdb:1399" (episodes only). */
    private fun titleIdOf(type: String, id: String): String = when {
        type != Stremio.TYPE_SERIES -> id
        id.startsWith("tt") -> id.substringBefore(':')
        else -> Stremio.splitForImdb(id)?.first ?: id.substringBefore(':')
    }

    // ── Seasons, as queues name them ("Show · Season 2") ──

    /** "Season 2" -> 2, in the app's own wording (R.string.season_n). */
    private fun seasonNumber(label: String): Int? {
        val sample = getString(R.string.season_n, 4096)
        val at = sample.indexOf("4096").takeIf { it >= 0 } ?: return null
        val prefix = sample.substring(0, at)
        val suffix = sample.substring(at + 4)
        if (label.length <= prefix.length + suffix.length || !label.startsWith(prefix) || !label.endsWith(suffix)) return null
        return label.substring(prefix.length, label.length - suffix.length).trim().toIntOrNull()
    }

    /** "Show · Season 2" (an episode's line in a queue) -> ("Show", 2); null when it isn't one. */
    private fun episodeParts(subtitle: String?): Pair<String, Int>? {
        val sub = subtitle?.trim() ?: return null
        if (" · " !in sub) return null
        val season = seasonNumber(sub.substringAfterLast(" · ").trim()) ?: return null
        val show = sub.substringBeforeLast(" · ").trim().takeIf { it.isNotEmpty() } ?: return null
        return show to season
    }

    /** The season an item belongs to (its line's season), else the whole line: the Episodes panel's grouping. */
    private fun seasonOf(ch: ChannelEntity?): String? {
        val sub = ch?.groupTitle ?: return null
        return episodeParts(sub)?.second?.toString() ?: sub
    }

    // ── Loading cover (R1-04, T37) ──

    private val cover by lazy { TvLoadingCover(binding) }
    /** The item the loading cover is up for (null = down). */
    private var coverFor: String? = null
    /** The cover's own stream is set: a READY now is this item's, never the one before. */
    private var coverMedia = false
    /** Track filled before the stream was set (the search, a torrent's opening); the buffer fills the rest. */
    private var coverBase = 0f
    private var coverArtJob: Job? = null
    /** The controls and panels wear the playing title's colour (a channel: Lumora's own). */
    private val light = com.fahadali.lumora.tv.TvPageLight(this)
    /** The art key [coverArtJob] looks for. */
    private var coverArtFor: String? = null

    /** Films and episodes (Stremio and IPTV); not live channels, nor Stremio's TV channels. */
    private fun wantsCover(ch: ChannelEntity): Boolean {
        if (ch.kind == Kind.LIVE) return false
        val type = Stremio.parseKey(ch.url)?.first ?: return true
        return type != Stremio.TYPE_TV && type != Stremio.TYPE_CHANNEL
    }

    private fun setupCover() {
        // Not while the cover is already fading away (the film is starting under it).
        cover.chooseButton.setOnClickListener { if (coverFor != null) chooseSourceFromCover() }
        cover.cancelButton.setOnClickListener { if (coverFor != null) finish() }
    }

    /** The centre spinner; the loading cover shows progress its own way (and the error card none). */
    private fun setSpinner(on: Boolean) {
        binding.buffering.isVisible = on && coverFor == null && !binding.error.isVisible
    }

    /**
     * Up for [ch] (first open, the next episode, another source, Retry): its art (kept when it's the
     * same title), its name / logo, the episode, and an empty track. Whatever played stops now: no
     * sound behind the cover, and no READY of its own to lift it.
     */
    private fun showCover(ch: ChannelEntity) {
        // The film before may still be warming its sound: its end must not lift this one's cover.
        warmSound.cancel()
        coverFor = ch.url
        coverMedia = false
        coverBase = 0f
        handler.removeCallbacks(coverTick)
        player.stop()
        handler.removeCallbacks(hideBanner)
        binding.banner.isVisible = false
        binding.buffering.isVisible = false
        hidePause()
        setControlsVisible(false)
        if (partsReady()) {
            skipPill.hide()
            infoBar.hide()
        }
        val sub = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }?.subtitle ?: ch.groupTitle
        val episode = episodeParts(sub)
        val title = com.fahadali.lumora.ui.common.Titles.clean(episode?.first ?: ch.name)
        val key = artKeyOf(ch)
        val stremio = Stremio.parseKey(ch.url) != null
        cover.show(key, title, episode?.let { episodeLine(ch.name, it.second) }, chooser = stremio)
        // IPTV films start at once (no source to find): just "Loading…" until the track fills.
        if (!stremio) cover.status(getString(R.string.loading))
        cover.focus()
        // Its art: what the pages already know (instant), else asked for in the background. Never
        // waited for: the stream doesn't start any later for it.
        val missing = cover.backdropUrl == null || cover.logoUrl == null
        if (key != null && (key != coverArtFor || (missing && coverArtJob?.isActive != true))) loadCoverArt(key)
    }

    /** "S1 · E3  ·  Pilot" from a queue item's "3. Pilot" and its season. */
    private fun episodeLine(name: String, season: Int): String {
        val fallback = getString(R.string.season_n, season) + "  ·  " + name
        val m = Regex("""^(\d+)\.\s*(.*)$""").find(name.trim()) ?: return fallback
        val number = m.groupValues[1].toIntOrNull() ?: return fallback
        val title = m.groupValues[2].trim()
        val short = getString(R.string.episode_short, season, number)
        return if (title.isEmpty()) short else "$short  ·  $title"
    }

    /** The title whose art the cover shows: "series:tt123" for every episode of a show. */
    private fun artKeyOf(ch: ChannelEntity): String? {
        Stremio.parseKey(ch.url)?.let { (type, id) -> return "$type:" + titleIdOf(type, id) }
        val details = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }?.detailsChannelId
        return if (details != null) "row:$details" else "url:${ch.url}"
    }

    private fun loadCoverArt(key: String) {
        coverArtJob?.cancel()
        coverArtFor = key
        val poster = (queueItems.getOrNull(index)?.poster ?: current?.logo)?.takeIf { it.isNotBlank() }
        coverArtJob = lifecycleScope.launch {
            val mc = metaChannel()
            // The TV pages' copy first (the title page or hero just had it), else its own source.
            val info = mc?.let { com.fahadali.lumora.tv.TvMeta.cached(it) ?: com.fahadali.lumora.tv.TvMeta.of(this@TvPlayerActivity, it) }
            // No meta (a plain IPTV film): its poster, washed into a backdrop by TvBackdrop.
            cover.setArt(key, info?.backdrop ?: poster, info?.logo)
            current?.let { light.of(it.url, info?.backdrop, poster) }
        }
    }

    private val warmSound by lazy { WarmSound(player, handler) }

    /** The sound now playing goes out undecoded (Dolby to a soundbar): its clock is the device's word. */
    private var rawSound = false

    /** Down: [fade] once its stream is ready, at once otherwise (an error, live, a hand-off). */
    private fun hideCover(fade: Boolean) {
        if (coverFor == null) return
        coverFor = null
        coverMedia = false
        warmSound.cancel()
        handler.removeCallbacks(coverTick)
        cover.hide(fade)
        if (fade) sayAge()
        // Still loading underneath (no card): the plain spinner takes over.
        val state = player.playbackState
        if (!fade) setSpinner(state == Player.STATE_BUFFERING || (state == Player.STATE_IDLE && !firstFrameShown))
    }

    /** The stream is set: from here the track follows the player's buffer. */
    private fun followCoverBuffering() {
        coverMedia = true
        coverBase = cover.filled
        handler.removeCallbacks(coverTick)
        handler.postDelayed(coverTick, COVER_TICK_MS)
    }

    /** Fills towards "ready" as the player buffers (it starts at [COVER_START_BUFFER_MS] of video). */
    private val coverTick: Runnable = object : Runnable {
        override fun run() {
            if (coverFor == null) return
            if (player.playbackState == Player.STATE_BUFFERING) {
                val f = (player.totalBufferedDuration.toFloat() / COVER_START_BUFFER_MS).coerceIn(0f, 1f)
                // Up to 95%: READY completes it.
                if (f > 0f) cover.progress(coverBase + (0.95f - coverBase) * f)
            }
            handler.postDelayed(this, COVER_TICK_MS)
        }
    }

    /**
     * Choose source on the cover: the search stops, and the Sources page (the title page's own,
     * with the cover's art) opens; its pick plays from the same place.
     */
    private fun chooseSourceFromCover() {
        val ch = current ?: return
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        val at = startingAt
        playJob?.cancel()
        playToken++ // a start already past its last check can't touch the player now
        // Its stream already set and buffering: stopped, or it would start behind the Sources page.
        if (coverMedia) {
            player.stop()
            coverMedia = false
        }
        handler.removeCallbacks(coverTick)
        cover.status(getString(R.string.tv_r1_player_cover_pick))
        val poster = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }?.poster ?: ch.logo
        com.fahadali.lumora.tv.TvSources.show(this, cover.look(poster), type, id, playlistId, ch.url) { s ->
            if (current !== ch) return@show
            pickedStreams[ch.url] = s
            lastStream = s
            pendingSeekMs = at?.takeIf { it > 0 }
            play()
        }
    }

    // ── The map over the film, and who it is for ──

    private val backHold = com.fahadali.lumora.tv.TvBackHold { openMap() }

    /** Hold Back: what is wanted most, an arrow away. Not while something else is up, nor before there is a film. */
    private fun openMap(): Boolean {
        if (!::binding.isInitialized || coverFor != null || focusOverlayOpen() || pauseShown || postHolding || current == null) return false
        val has = currentActions()
        fun place(a: TvPlayerActions.Action) = if (a in has) TvPlayerMap.Place(pillIcon(a), pillLabel(a)) { onAction(a) } else null
        val live = liveChannel()
        val places = LinkedHashMap<Spot, TvPlayerMap.Place>()
        fun put(spot: Spot, p: TvPlayerMap.Place?) { if (p != null) places[spot] = p }
        put(Spot.UP, place(TvPlayerActions.Action.CHANNELS) ?: place(TvPlayerActions.Action.SOURCES))
        put(Spot.DOWN, place(TvPlayerActions.Action.AUDIO_SUBS))
        put(Spot.LEFT, place(TvPlayerActions.Action.EPISODES) ?: place(TvPlayerActions.Action.LAST_CHANNEL)
            ?: if (live) null else TvPlayerMap.Place(R.drawable.tv_ic_history, getString(R.string.start_over)) { player.seekTo(0); player.play() })
        put(Spot.RIGHT, place(TvPlayerActions.Action.NEXT_EPISODE) ?: place(TvPlayerActions.Action.FAVOURITE) ?: place(TvPlayerActions.Action.MORE))
        put(Spot.MIDDLE, TvPlayerMap.Place(R.drawable.tv_ic_play, getString(R.string.tv_r3pp_continue)) { if (!live) player.play() })
        setControlsVisible(false)
        TvPlayerMap(this, places).open()
        return true
    }

    private val ageCard by lazy { TvAgeCard(root) }
    private var ageJob: Job? = null
    /** The film it has been said for. */
    private var ageFor: String? = null

    /** The film is up: who it is for, once, from its start or wherever it goes on. */
    private fun sayAge() {
        val url = current?.url ?: return
        if (url == ageFor || isLive()) return
        ageFor = url
        ageJob?.cancel()
        ageCard.hide()
        ageJob = lifecycleScope.launch {
            // Its addon's or its playlist's own word first (series too), else the open data's (films only).
            val info = metaChannel()?.let { com.fahadali.lumora.tv.TvMeta.cached(it) ?: com.fahadali.lumora.tv.TvMeta.of(this@TvPlayerActivity, it) }
            val (type, id) = Stremio.parseKey(url) ?: ("" to "")
            val rating = com.fahadali.lumora.data.stremio.AgeRating.read(info?.certification)
                ?: (if (type == Stremio.TYPE_MOVIE && id.startsWith("tt")) app.ageRatings.of(id) else null) ?: return@launch
            val kinds = info?.genres.orEmpty()
            // Not into the controls, and not late: it belongs to the beginning.
            if (current?.url == url && coverFor == null && !controlsShown && !isFinishing) ageCard.show(rating, kinds)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = com.fahadali.lumora.tv.TvSound.key(this, event) { keys(event) }

    private fun keys(event: KeyEvent): Boolean {
        if (backHold.key(event)) return true
        if (event.action == KeyEvent.ACTION_DOWN && ::binding.isInitialized) {
            // Someone is there: "Are you still watching?" counts from the last key (any key).
            noteKey()
            // Moving around the controls with the remote keeps them up.
            if (controlsShown) scheduleHide()
            // The film ended on its post-play card: someone's there, it stays longer.
            if (postHolding) {
                handler.removeCallbacks(postPlayDone)
                handler.postDelayed(postPlayDone, POST_PLAY_HOLD_MS)
            }
        }
        val handled = super.dispatchKeyEvent(event)
        // The channel list has no close callback: closed by this key (a pick, Back), the cards come back.
        if (drawerWatch) {
            handler.removeCallbacks(drawerCheck)
            if (!drawerOpen()) drawerCheck.run() else handler.postDelayed(drawerCheck, DRAWER_CHECK_MS)
        }
        return handled
    }

    // ── Episodes (T43) ──

    /**
     * The Episodes panel over the video, which keeps playing: the queue's episodes by season with
     * their stills, ticks and time left, focus on the playing one. A pick plays it.
     */
    private fun openEpisodes(from: TvPlayerActions.Action?) {
        val ch = current ?: return
        if (!queueMode || channels.size < 2) return
        val pid = playlistId
        val watched = if (pid >= 0) app.watchedFor(pid) else app.watched
        fun rows(progress: Map<String, WatchProgressEntity>): List<TvEpisodesPanel.Row> = channels.mapIndexed { i, c ->
            val item = queueItems.getOrNull(i)?.takeIf { it.url == c.url }
            val title = item?.title ?: c.name
            val sub = item?.subtitle ?: c.groupTitle
            val nums = PlayerRules.episodeNumbers(c.url, title, sub)
            val p = progress[c.url]?.takeIf { it.durationMs > 0 && it.positionMs > 0 }
            TvEpisodesPanel.Row(
                url = c.url,
                season = nums?.first ?: episodeParts(sub)?.second ?: 1,
                number = nums?.second ?: (i + 1),
                title = PlayerRules.episodeTitle(title),
                still = item?.poster ?: c.logo,
                watched = watched.isWatched(c.url),
                progress = p?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) },
                upcoming = false,
                airDay = null,
                leftMs = p?.let { (it.durationMs - it.positionMs).coerceAtLeast(0L) },
            )
        }.let { r -> if (shuffled) r.sortedWith(compareBy({ it.season }, { it.number })) else r }
        panelFrom = from
        hidePause()
        setControlsVisible(false)
        episodes().open(
            rows(emptyMap()), ch.url,
            onPick = { url ->
                // The panel has closed by now: no controls coming back over the new episode.
                panelFrom = null
                val to = channels.indexOfFirst { it.url == url }
                if (to >= 0 && to != index) zap(to - index)
            },
            onClose = { afterPanel() },
        )
        syncParts()
        // Their places: one query for the whole queue, rebound in place when it is back.
        lifecycleScope.launch {
            val progress = try {
                repo.progressFor(pid, channels.map { it.url })
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            if (episodesPanel?.isOpen == true) episodes().update(rows(progress))
        }
    }

    // ── Audio & subtitles (T45, T47) ──

    /**
     * The one Audio & subtitles panel (the pill and the remote's MENU key): the stream's audio and
     * subtitle tracks, the addons' subtitles by language (they come in later), Subtitle style, and
     * Sync while a file of ours is showing. The video keeps playing.
     */
    private fun openTracks(from: TvPlayerActions.Action?) {
        val ch = current ?: return
        panelFrom = from
        tracksFrom = from
        hidePause()
        setControlsVisible(false)
        if (partsReady()) infoBar.hide()
        showTracks()
        syncParts()
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        if (type == Stremio.TYPE_TV || type == Stremio.TYPE_CHANNEL) return
        // The addons' subtitles: "Searching your addons…" until they answer (usually asked already).
        tracks().setAddonSubtitles(null) { item -> pickAddonSub(item) }
        tracksJob?.cancel()
        tracksJob = lifecycleScope.launch {
            val waiting = addonSubs?.takeIf { addonSubsFor == ch.url && !it.isCancelled }
            val list = try {
                waiting?.await() ?: stremioRepo.subtitles(type, id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            if (current !== ch || tracksPanel?.isOpen != true) return@launch
            val lay = {
                addonSubList = fileSubs.ranked(list)
                tracks().setAddonSubtitles(TvTracksPanel.addonGroups(this@TvPlayerActivity, addonSubList, textLanguage(), ::subtitleDetail)) { item -> pickAddonSub(item) }
            }
            // What was made for exactly this file may come in while the panel is open.
            fileSubs.onMade = { if (current === ch && tracksPanel?.isOpen == true) lay() }
            resolved?.takeIf { sourceSetFor == ch.url }?.let { fileSubs.playing(it, pickedStreams[ch.url] ?: lastStream, type, id, ask = true) }
            lay()
        }
    }

    /** The panel's tracks as they are now (opened, or again after a change: rows replaced in place). */
    private fun showTracks() {
        trackKeys.clear()
        tracks().open(
            trackItems(C.TRACK_TYPE_AUDIO), trackItems(C.TRACK_TYPE_TEXT), textLanguage()?.let(TvTracksPanel::languageName),
            onAudio = { item -> pickTrack(C.TRACK_TYPE_AUDIO, item) },
            onSubtitle = { item -> pickTrack(C.TRACK_TYPE_TEXT, item) },
            onClose = {
                tracksJob?.cancel()
                afterPanel()
            },
        )
        tracks().setLook(subtitles.look)
        tracks().setSoundDelay(evenSound.delayMs) { evenSound.delayMs = it }
        tracks().setSecond({ item -> second.isIt(addonSubList.firstOrNull { it.url == item.key }?.lang) }) { item ->
            if (second.pick(item?.let { i -> addonSubList.firstOrNull { it.url == i.key }?.lang })) loadSecond()
        }
        showSync()
    }

    /** The sync strip while a file of ours is showing (embedded tracks can't move). */
    private fun showSync() {
        val panel = tracksPanel?.takeIf { it.isOpen } ?: return
        panel.setSync(
            if (subtitles.canSync) subtitles.delayMs else null,
            onDelay = { subtitles.delayMs = it },
            onReset = { subtitles.resetDelay() },
        )
    }

    /** onTracksChanged with the panel open: its rows follow (a pick, a file attached, the sync). */
    private fun refreshTracksPanel() {
        val panel = tracksPanel ?: return
        if (!panel.isOpen) return
        showTracks()
    }

    /** [type]'s tracks as the panel lists them, keyed for [pickTrack] ("audio:2:0"). */
    private fun trackItems(type: Int): List<TvTracksPanel.Item> {
        val out = ArrayList<TvTracksPanel.Item>()
        val disabled = type in player.trackSelectionParameters.disabledTrackTypes
        player.currentTracks.groups.forEachIndexed { gi, g ->
            if (g.type != type) return@forEachIndexed
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val key = "$type:$gi:$i"
                trackKeys[key] = g to i
                val language = languageName(f.language).takeIf { it.isNotBlank() && f.language != C.LANGUAGE_UNDETERMINED }
                val name = language ?: f.label?.takeIf { it.isNotBlank() } ?: getString(R.string.track_n, out.size + 1)
                val label = f.label?.takeIf { it.isNotBlank() && it != name }
                val detail = listOfNotNull(
                    label,
                    if (type == C.TRACK_TYPE_AUDIO) audioDetail(f, label) else null,
                    getString(R.string.tv_r3pl_sdh).takeIf { type == C.TRACK_TYPE_TEXT && f.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0 },
                    getString(R.string.tv_r3pl_forced).takeIf { type == C.TRACK_TYPE_TEXT && f.selectionFlags and C.SELECTION_FLAG_FORCED != 0 },
                    getString(R.string.tv_dock_picture).takeIf { type == C.TRACK_TYPE_TEXT && TvDockRules.isPicture(f.sampleMimeType, f.codecs) },
                ).joinToString(" · ").takeIf { it.isNotEmpty() }
                // A file of ours (added, or the addons' pick that came with the stream): it is that file, not the film's.
                val file = if (type == C.TRACK_TYPE_TEXT) subtitles.sourceOf(f.id) else null
                val from = file?.let { url ->
                    addonSubList.firstOrNull { it.url == url }?.source?.takeIf { it.isNotBlank() }
                        ?: getString(if (url.startsWith("http")) R.string.r2t_person_from_addons else R.string.tv_dock_your_file)
                }
                out += TvTracksPanel.Item(key, name, from ?: detail, selected = !disabled && g.isTrackSelected(i), file = file, picture = type == C.TRACK_TYPE_TEXT && TvDockRules.isPicture(f.sampleMimeType, f.codecs))
            }
        }
        return out
    }

    /**
     * "5.1 · DD+ · Atmos", "Stereo · AAC": the parts the track's own [label] doesn't already say
     * ("DTS Master Audio 5.1" then "5.1 · VND" said 5.1 twice, and VND was a mime type's fragment).
     */
    private fun audioDetail(f: androidx.media3.common.Format, label: String? = null): String? {
        val layout = when {
            f.channelCount > 2 -> PlayerRules.channelLayout(f.channelCount)
            f.channelCount == 2 -> "Stereo"
            f.channelCount == 1 -> "Mono"
            else -> null
        }
        val codec = codecName(f.sampleMimeType, f.codecs)
        val atmos = "Atmos".takeIf { PlayerRules.isAtmos(PlayerRules.AudioFacts(f.channelCount, f.sampleMimeType, f.codecs)) }
        val said = label?.lowercase().orEmpty()
        return listOfNotNull(layout, codec, atmos).filterNot { said.contains(it.lowercase()) }
            .joinToString(" · ").takeIf { it.isNotEmpty() }
    }

    /** An audio format's everyday name ("DTS-HD", "DD+", "TrueHD"), never a raw mime fragment. */
    private fun codecName(mime: String?, codecs: String?): String? = when (mime?.lowercase()) {
        "audio/ac3" -> "Dolby Digital"
        "audio/eac3", "audio/eac3-joc" -> "DD+"
        "audio/true-hd" -> "TrueHD"
        "audio/vnd.dts" -> "DTS"
        "audio/vnd.dts.hd", "audio/vnd.dts.hd;profile=lbr" -> "DTS-HD"
        "audio/vnd.dts.uhd;profile=p2" -> "DTS:X"
        "audio/mp4a-latm", "audio/aac" -> "AAC"
        "audio/opus" -> "Opus"
        "audio/flac" -> "FLAC"
        "audio/mpeg", "audio/mpeg-l2" -> "MP3"
        "audio/vorbis" -> "Vorbis"
        "audio/raw" -> "PCM"
        "audio/ac4" -> "AC-4"
        else -> codecs?.substringBefore('.')?.uppercase()?.takeIf { it.isNotBlank() && it.length <= 6 }
    }

    /**
     * A track picked in the panel ([item] null: subtitles off). The next episode keeps the choice:
     * its language and role (commentary, SDH…).
     */
    private fun pickTrack(type: Int, item: TvTracksPanel.Item?) {
        val b = player.trackSelectionParameters.buildUpon()
        val track = item?.let { trackKeys[it.key] }
        if (track == null) {
            if (type != C.TRACK_TYPE_TEXT) return
            b.setTrackTypeDisabled(type, true)
            // Off: the next episode (and the next title) starts without them too (no addon subtitles either).
            rememberSubtitles(false)
        } else {
            val (g, i) = track
            val f = g.getTrackFormat(i)
            b.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
            if (type == C.TRACK_TYPE_AUDIO) {
                sessionAudio = f.language
                b.setPreferredAudioLanguage(f.language).setPreferredAudioRoleFlags(f.roleFlags)
            } else {
                rememberSubtitles(true, f.language)
                b.setPreferredTextLanguage(f.language).setPreferredTextRoleFlags(f.roleFlags)
            }
        }
        player.trackSelectionParameters = b.build()
        // The strip follows the subtitles showing (it shows once the new track is in).
        handler.post { showSync() }
    }

    /** An addon's subtitle file: decoded (legacy encodings too, TvSubtitleController.attach) and shown. */
    private fun pickAddonSub(item: TvTracksPanel.Item) {
        val s = addonSubList.firstOrNull { it.url == item.key } ?: return
        // The next episode and the next title keep it: subtitles on, in this language.
        rememberSubtitles(true, s.lang)
        // The panel's tick says it is on: a notice would only cover the panel.
        subtitles.attach(android.net.Uri.parse(s.url), s.lang, quiet = tracksPanel?.isOpen == true)
    }

    /**
     * The remote's CC key, or OK held on Audio and subtitles: subtitles off, or on again with the track
     * that was on (else one in the language used last, the stream's own, else an addon's file for a Stremio title), with a short banner either way.
     */
    private fun toggleCaptions() {
        val params = player.trackSelectionParameters
        val showing = C.TRACK_TYPE_TEXT !in params.disabledTrackTypes && selectedFormat(C.TRACK_TYPE_TEXT) != null
        if (showing) {
            player.trackSelectionParameters = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            rememberSubtitles(false)
            showBanner(getString(R.string.gesture_subs_off))
            return
        }
        val want = textLanguage()
        val text = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val before = params.overrides.values.firstOrNull { o -> o.type == C.TRACK_TYPE_TEXT && o.trackIndices.isNotEmpty() && text.any { it.mediaTrackGroup == o.mediaTrackGroup } }
        val pick = before?.let { o -> text.first { it.mediaTrackGroup == o.mediaTrackGroup } to o.trackIndices.first() }
            ?: text.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSupported(it) && com.fahadali.lumora.data.Lang.same(g.getTrackFormat(it).language, want) }?.let { g to it } }
            ?: text.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSupported(it) }?.let { g to it } }
        if (pick != null) {
            val f = pick.first.getTrackFormat(pick.second)
            player.trackSelectionParameters = params.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(pick.first.mediaTrackGroup, pick.second))
                .setPreferredTextLanguage(f.language)
                .build()
            rememberSubtitles(true, f.language)
            val name = languageName(f.language).ifBlank { f.label.orEmpty() }
            showBanner(if (name.isBlank()) getString(R.string.gesture_subs_on) else getString(R.string.tv_r3pl_subs_on, name))
            return
        }
        // None in the stream: the addons' best match in your language (a Stremio title).
        val ch = current
        val key = ch?.url?.let { Stremio.parseKey(it) }
        if (ch == null || key == null) {
            showBanner(getString(R.string.tv_r3pl_subs_none))
            return
        }
        rememberSubtitles(true)
        lifecycleScope.launch {
            val subs = try {
                addonSubs?.takeIf { addonSubsFor == ch.url && !it.isCancelled }?.await() ?: stremioRepo.subtitles(key.first, key.second)
            } catch (e: kotlinx.coroutines.CancellationException) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            if (current !== ch) return@launch
            val best = subs.firstOrNull { com.fahadali.lumora.data.Lang.same(it.lang, want) } ?: subs.firstOrNull()
            if (best == null) {
                showBanner(getString(R.string.tv_r3pl_subs_none))
                return@launch
            }
            rememberSubtitles(true, best.lang)
            subtitles.attach(android.net.Uri.parse(best.url), best.lang, quiet = true)
            showBanner(getString(R.string.tv_r3pl_subs_on, languageName(best.lang)))
        }
    }

    // ── Live TV: the channel list, the info bar, channel numbers (T49, T53) ──

    /**
     * The channel list: the two-pane one (groups | channels with now / next) for a playlist's
     * channels, the one-pane one for pasted links. Opened by OK / Left / GUIDE with the controls
     * hidden ([from] null) or by the Channels pill.
     */
    private fun openChannels(from: TvPlayerActions.Action?): Boolean {
        val ch = current ?: return false
        if (!liveChannel()) return false
        val twoPane = playlistId >= 0 && ch.playlistId >= 0 && ch.id > 0
        if (!twoPane && channels.size < 2) return false
        pickingSound = false
        drawer.heading(null)
        panelFrom = from
        cancelNumber()
        hidePause()
        setControlsVisible(false)
        if (partsReady()) infoBar.hide()
        if (twoPane) drawer.openWithGroups(playlistId, zapGroup, zapFavourites, channels, index)
        else drawer.open(channels, index)
        drawerWatch = true
        syncParts()
        return true
    }

    /**
     * A channel picked in the two-pane list. From the list that plays: a zap. From another group:
     * that group becomes the zapping list (CH+ / CH-, the numbers and the list open on it), and the
     * intent follows (so a catch-up's Back to live plays the right channel).
     */
    private fun pickFromDrawer(list: List<ChannelEntity>, at: Int, group: String?, favoritesOnly: Boolean) {
        panelFrom = null
        val pick = list.getOrNull(at) ?: return
        val sameList = group == zapGroup && favoritesOnly == zapFavourites && list.size == channels.size &&
            list.indices.all { list[it].url == channels[it].url }
        if (sameList) {
            if (at != index) jumpTo(at)
            return
        }
        val playing = current
        zapGroup = group
        zapFavourites = favoritesOnly
        if (playing != null && pick.url == playing.url) {
            // The same channel, found in another group: the list changes, the stream doesn't.
            channels = list
            index = at
            followIntent()
            updateActions()
            return
        }
        saveProgress()
        rescueTried.clear()
        rescuing = false
        lastChannel = playing
        channels = list
        index = at
        followIntent()
        play()
        binding.root.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
    }

    /** The info bar for [ch] (every zap): waits a moment for its guide, so it comes up once, complete. */
    private fun showInfoBar(ch: ChannelEntity) {
        infoShownFor = ch.url
        handler.removeCallbacks(infoFallback)
        if (guideFor == ch.url) {
            showInfoBarNow(ch)
            return
        }
        infoWanted = ch.url
        handler.postDelayed(infoFallback, INFO_WAIT_MS)
    }

    /** Up now (Right, INFO, a zap): the channel's number, logo, what's on with its progress, and what's next. */
    private fun showInfoBarNow(ch: ChannelEntity) {
        if (!partsReady()) return
        handler.removeCallbacks(infoFallback)
        infoWanted = null
        if (!liveChannel() || current !== ch || controlsShown || coverFor != null || binding.error.isVisible ||
            focusOverlayOpen() || isInPip()
        ) return
        val now = guideNow?.takeIf { guideFor == ch.url }
        val next = guideNext?.takeIf { guideFor == ch.url }
        infoBar.show(ch, (index + 1).takeIf { channels.size > 1 }, now, next, ch.logo)
    }

    /** Right / INFO: the info bar; again while it is up: the controls (the way to them on live TV). */
    private fun infoOrControls() {
        val ch = current ?: return
        if (partsReady() && infoBar.isShown) {
            infoBar.hide()
            setControlsVisible(true)
            (binding.actionRow.getChildAt(0) ?: binding.btnPlayPause).requestFocus()
        } else showInfoBarNow(ch)
    }

    // ── The guide over the picture, recordings, the last channels (2026-12-26) ──

    /** The guide stands over the channel; its keys are its own. */
    private var guideOpen = false
    private var lastChannels: TvLastChannels? = null
    /** Watching a programme from the provider's recording: the channel to go back to. */
    private var liveReturn: Intent? = null

    /** Clears the picture for something that stands over it. */
    private fun clearPicture() {
        cancelNumber()
        hidePause()
        setControlsVisible(false)
        if (partsReady()) infoBar.hide()
    }

    /** False: a channel of no playlist has no guide. */
    private fun openGuide(): Boolean {
        val ch = current ?: return false
        if (!liveChannel() || playlistId < 0 || guideOpen) return false
        guideOpen = true
        clearPicture()
        syncParts()
        lifecycleScope.launch {
            val playlist = repo.getPlaylist(playlistId)
            if (playlist == null || isFinishing) {
                guideOpen = false
                return@launch
            }
            val title = zapGroup ?: getString(if (zapFavourites) R.string.tv_favourite_channels else R.string.tv_all_channels)
            com.fahadali.lumora.tv.TvGuide.open(
                this@TvPlayerActivity, playlist, zapGroup, zapFavourites, title,
                com.fahadali.lumora.tv.TvGuide.Over(
                    ch.url,
                    watch = { pick, list -> pickFromDrawer(list, list.indexOfFirst { it.url == pick.url }, zapGroup, zapFavourites) },
                    play = ::playRecording,
                    closed = {
                        guideOpen = false
                        syncParts()
                        followList()
                    },
                ),
            )
        }
        return true
    }

    /** A channel hidden or renamed in the guide: Up / Down and the numbers follow, and what plays goes on. */
    private fun followList() {
        val pid = playlistId
        val group = zapGroup
        val favourites = zapFavourites
        lifecycleScope.launch {
            val now = repo.channelsForZapping(pid, Kind.LIVE, group, favourites)
            val playing = current ?: return@launch
            if (!liveChannel() || pid != playlistId || group != zapGroup || favourites != zapFavourites || now.isEmpty()) return@launch
            val at = now.indexOfFirst { it.url == playing.url }
            if (at < 0 || now.size == channels.size && now.indices.all { now[it] == channels[it] }) return@launch
            channels = now
            index = at
            updateHeader()
            updateActions()
        }
    }

    private fun playRecording(recording: Intent) {
        if (liveReturn == null) liveReturn = Intent(intent)
        setIntent(recording)
        load(recording)
    }

    private fun backToLive() {
        val live = liveReturn ?: return
        liveReturn = null
        setIntent(live)
        load(live)
    }

    /** OK on a live channel. With nothing watched before it: the channel list, as ever. */
    private fun openLast() {
        val ch = current ?: return
        if (playlistId < 0) {
            if (!openChannels(null)) showControlsOnPlay()
            return
        }
        lifecycleScope.launch {
            val last = repo.observeRecentChannels(playlistId).first().filter { it.url != ch.url && it.kind == Kind.LIVE }.take(TvLastChannels.MOST)
            if (current !== ch || focusOverlayOpen() || controlsShown || isFinishing) return@launch
            if (last.isEmpty()) {
                if (!openChannels(null)) showControlsOnPlay()
                return@launch
            }
            clearPicture()
            lastChannels = TvLastChannels(
                this@TvPlayerActivity, playlistId, ch, (index + 1).takeIf { channels.size > 1 }, guideNow?.takeIf { guideFor == ch.url }, last,
                pick = { switchToFeed(it) }, more = ::showControlsOnPlay,
                closed = {
                    lastChannels = null
                    syncParts()
                },
            )
            syncParts()
        }
    }

    /** A digit on live TV: "12_" top-end, the 12th channel of the list 1.5 s after the last digit (OK: at once). */
    private fun typeNumber(digit: Int) {
        // The controls step away: OK then zaps to the number (not the pill under the remote).
        if (controlsShown) setControlsVisible(false)
        typedNumber = TvPlayerActions.typeDigit(typedNumber, digit)
        val complete = TvPlayerActions.numberComplete(typedNumber, channels.size)
        binding.channelNumber.text = if (complete) typedNumber else typedNumber + "_"
        binding.channelNumber.contentDescription = getString(R.string.tv_r3pl_channel_number_desc, typedNumber)
        binding.channelNumber.isVisible = true
        handler.removeCallbacks(numberCommit)
        // No longer number can follow: it zaps a moment later (long enough to read), else after the wait.
        handler.postDelayed(numberCommit, if (complete) NUMBER_SHOWN_MS else TvPlayerActions.NUMBER_WAIT_MS)
        syncParts()
    }

    private fun commitNumber() {
        handler.removeCallbacks(numberCommit)
        val typed = typedNumber
        typedNumber = ""
        binding.channelNumber.isVisible = false
        syncParts()
        if (typed.isEmpty()) return
        val at = TvPlayerActions.channelIndex(typed, channels.size)
        when {
            at == null -> showBanner(getString(R.string.tv_r3pl_no_channel, typed))
            at == index -> current?.let { showInfoBarNow(it) }
            else -> jumpTo(at)
        }
    }

    /** Back while typing: the number goes, nothing changes. */
    private fun cancelNumber() {
        if (typedNumber.isEmpty() && !binding.channelNumber.isVisible) return
        handler.removeCallbacks(numberCommit)
        typedNumber = ""
        binding.channelNumber.isVisible = false
        syncParts()
    }

    // ── The media session (T53) ──

    /**
     * The TV's media controls, Google Assistant and Bluetooth remotes reach the player through its
     * session: made once the player is READY (it shows what plays), released before the player.
     */
    private fun ensureSession() {
        if (session != null || sessionTried || isFinishing) return
        sessionTried = true
        val s = TvMediaSession(
            this, player,
            canGo = { d -> canStep(d) },
            go = { d -> handler.post { if (!isFinishing && canStep(d)) zap(d) } },
            onUserAction = { noteKey() },
            // A held start: "play" from the Assistant answers the question with Continue.
            onPlayRequest = {
                if (holdFor != null && stillShown()) {
                    stillCard?.hide()
                    stillContinue()
                    true
                } else false
            },
        )
        session = s.takeIf { it.isActive }
        current?.let { updateSessionMetadata(it) }
    }

    /** What the session shows: the show (or film, or channel), the episode or what's on, its picture. */
    private fun updateSessionMetadata(ch: ChannelEntity) {
        val s = session ?: return
        if (current !== ch) return
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        val heading = currentHeading()
        val live = liveChannel()
        val title = heading?.show?.let { Titles.clean(it) } ?: if (live) ch.name else Titles.clean(item?.title ?: ch.name)
        val sub = heading?.let { episodeCode(it.season, it.episode, it.title) }
            ?: if (live) guideNow?.takeIf { guideFor == ch.url }?.title else null
        s.setMetadata(title, sub, item?.poster ?: ch.logo)
    }

    private fun updateProgress() {
        updateActions()
        updateClock()
        refreshBadges()
        val live = isLive()
        binding.liveBadge.isVisible = live && behindLive() == null
        binding.seekBar.isVisible = !live
        binding.position.isVisible = !live
        binding.duration.isVisible = !live
        if (live || userSeeking) return
        val duration = player.duration.coerceAtLeast(1)
        // The scrub marker (T40) while it moves: the bar and the time show where it will land.
        val target = if (partsReady()) scrubber.targetMs else null
        val shown = target ?: placeNow()
        binding.seekBar.progress = (shown * 1000 / duration).toInt()
        binding.seekBar.secondaryProgress = (player.bufferedPosition * 1000 / duration).toInt()
        binding.position.text = formatTime(shown)
        binding.duration.text = formatTime(player.duration)
        if (binding.seekBar.isFocused) updateHint(binding.seekBar)
    }

    private fun showBanner(text: String, long: Boolean = false) {
        // The loading cover says it under the title instead (no pill over its art, no spinner).
        if (coverFor != null) {
            cover.status(text)
            return
        }
        binding.banner.text = text
        binding.banner.isVisible = true
        handler.removeCallbacks(hideBanner)
        handler.postDelayed(hideBanner, if (long) 4500 else 2000)
    }

    /** Brightness / volume: slim bar at the top, no numbers (Apple TV style). */
    private fun showLevel(@DrawableRes icon: Int, percent: Int) {
        binding.indicator.isVisible = false
        binding.levelPill.animate().cancel()
        binding.levelPill.alpha = 1f
        binding.levelIcon.setImageResource(icon)
        binding.levelBar.progress = percent
        binding.levelPill.isVisible = true
        handler.removeCallbacks(hideIndicator)
    }

    private fun showIndicator(@DrawableRes icon: Int, text: String, percent: Int?) {
        binding.levelPill.isVisible = false
        binding.indicatorIcon.setImageResource(icon)
        binding.indicatorText.text = text
        binding.indicatorProgress.isVisible = percent != null
        percent?.let { binding.indicatorProgress.progress = it }
        binding.indicator.isVisible = true
        handler.removeCallbacks(hideIndicator)
    }

    // ── Gestures ────────────────────────────────────────────────────────────────

    override fun onSingleTap() = setControlsVisible(!controlsShown)

    private var tapX = 0f
    private var tapY = 0f
    private var seekStreakZone: GestureLayer.Zone? = null
    private var seekStreakMs = 0L
    private var seekStreakAt = 0L

    override fun onTapAt(x: Float, y: Float) { tapX = x; tapY = y }

    private val audioCard by lazy {
        AudioOnlyCard(this).also {
            // Over the video surface, under the gesture layer and the controls.
            (binding.root as android.widget.FrameLayout).addView(it, binding.root.indexOfChild(binding.gestureLayer),
                android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        }
    }

    /** YouTube-style: an arc on the tapped side; quick repeat taps add up (+10s, +20s, …). */
    private val seekRipple by lazy {
        SeekRipple(this).also {
            (binding.root as android.widget.FrameLayout).addView(it, binding.root.indexOfChild(binding.gestureLayer) + 1,
                android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        }
    }

    override fun onDoubleTap(zone: GestureLayer.Zone) {
        if (zone == GestureLayer.Zone.CENTER || isLive()) {
            togglePlayPause()
            return
        }
        val forward = zone == GestureLayer.Zone.RIGHT
        val now = android.os.SystemClock.uptimeMillis()
        if (zone != seekStreakZone || now - seekStreakAt > 900) seekStreakMs = 0
        seekStreakZone = zone
        seekStreakAt = now
        val step = settings.seekStepMs
        seekStreakMs += step
        val target = if (forward) placeNow() + step else (placeNow() - step).coerceAtLeast(0)
        player.seekTo(if (player.duration > 0) target.coerceAtMost(player.duration) else target)
        com.fahadali.lumora.ui.common.Motion.tick(binding.gestureLayer)
        seekRipple.show(forward, (if (forward) "+" else "-") + "${seekStreakMs / 1000}s", tapX, tapY)
    }

    override fun onBrightnessDrag(delta: Float) {
        val attrs = window.attributes
        val currentValue = if (attrs.screenBrightness >= 0) attrs.screenBrightness else systemBrightness()
        val value = (currentValue + delta).coerceIn(0.01f, 1f)
        // Top of the range = the panel's full manual brightness.
        attrs.screenBrightness = if (value >= 0.995f) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL else value
        window.attributes = attrs
        showLevel(R.drawable.tv_ic_brightness, (value * 100).roundToInt())
    }

    override fun onVolumeDrag(delta: Float) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (binding.levelPill.isVisible.not()) {
            volumeLevel = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
        }
        volumeLevel = (volumeLevel + delta * max).coerceIn(0f, max.toFloat())
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, volumeLevel.roundToInt(), 0)
        val pct = (volumeLevel / max * 100).roundToInt()
        showLevel(if (pct == 0) R.drawable.tv_ic_mute else R.drawable.tv_ic_volume, pct)
    }

    override fun onHorizontalDrag(total: Float) {
        if (isLive()) {
            val dir = if (total > 0) getString(R.string.previous_channel) else getString(R.string.next_channel)
            if (abs(total) > ZAP_THRESHOLD) showIndicator(if (total > 0) R.drawable.ic_skip_previous else R.drawable.ic_skip_next, dir, null)
            return
        }
        // Nothing known about the length yet (still loading): no seeking.
        if (player.duration == C.TIME_UNSET || player.duration <= 0) return
        // Full-width swipe = 2 minutes, scaled down for short content.
        val range = minOf(120_000L, player.duration)
        val target = (placeNow() + (total * range).toLong()).coerceIn(0, player.duration)
        seekPreviewMs = target
        val diff = (target - placeNow()) / 1000
        val sign = if (diff >= 0) "+" else "-"
        showIndicator(R.drawable.tv_ic_swap, "${formatTime(target)}  ($sign${abs(diff)}s)", null)
    }

    override fun onHorizontalEnd(total: Float) {
        if (isLive()) {
            // Swipe right = previous channel, like flipping pages.
            if (abs(total) > ZAP_THRESHOLD) zap(if (total > 0) -1 else 1)
        } else {
            seekPreviewMs?.let(player::seekTo)
        }
        seekPreviewMs = null
    }

    // ── Multi-finger ──

    override fun onPinch(zoomIn: Boolean) {
        // Walk through every picture shape: spread = next, pinch = previous.
        resizeModeIndex = (resizeModeIndex + if (zoomIn) 1 else -1).mod(AspectMode.entries.size)
        val target = AspectMode.from(resizeModeIndex)
        applyAspect()
        // Picture breathes into its new shape.
        binding.playerView.scaleX = if (zoomIn) 0.94f else 1.06f
        binding.playerView.scaleY = binding.playerView.scaleX
        binding.playerView.animate().scaleX(1f).scaleY(1f).setDuration(320)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
        showBanner(getString(target.label))
    }

    override fun onTwoFingerTap() {
        togglePlayPause()
        showBanner(getString(if (player.isPlaying) R.string.gesture_play else R.string.gesture_pause))
    }

    override fun onTwoFingerSwipe(dx: Int, dy: Int) {
        when {
            dx != 0 && !isLive() -> {
                val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                val now = speeds.indexOfFirst { it >= player.playbackParameters.speed - 0.01f }.coerceAtLeast(0)
                val next = (now + dx).coerceIn(0, speeds.lastIndex)
                player.setPlaybackSpeed(speeds[next])
                showBanner("${speeds[next]}x")
            }
            dx != 0 -> {
                resizeModeIndex = (resizeModeIndex + dx).mod(AspectMode.entries.size)
                applyAspect()
                showBanner(getString(AspectMode.from(resizeModeIndex).label))
            }
            dy != 0 -> {
                val on = dy < 0
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on).build()
                showBanner(getString(if (on) R.string.gesture_subs_on else R.string.gesture_subs_off))
            }
        }
    }

    override fun onGestureEnd() {
        handler.removeCallbacks(hideIndicator)
        handler.postDelayed(hideIndicator, 600)
    }

    private fun systemBrightness(): Float = try {
        Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
    } catch (_: Settings.SettingNotFoundException) {
        0.5f
    }

    override fun onResume() {
        super.onResume()
        // The app requests the display's top refresh rate for browsing screens; the player lets
        // ExoPlayer match the video's frame rate instead.
        window.attributes = window.attributes.apply { preferredDisplayModeId = 0; preferredRefreshRate = 0f }
    }

    // ── Remote / keyboard ───────────────────────────────────────────────────────

    /** [v] is inside the player's own views (not a page laid over it, like the Sources page). */
    private fun inPlayer(v: View?): Boolean = v != null && generateSequence(v.parent) { it.parent }.any { it === binding.root }

    private fun isOkKey(code: Int) = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
        code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A

    /**
     * KEY ORDER (R3-11), first to last. Back never comes here as a rule of its own: it goes through
     * OnBackPressedDispatcher, newest first (the open panel's, list's or card's own callback, then the
     * player's: the menu sheet, the one-pane channel list, the number being typed, the scrub marker,
     * the controls, the next card, the info bar, leave), and closes the topmost thing only.
     *  1. The loading cover and the error card: their pills (unless something is open over them).
     *  2. An open panel, sheet or channel list, then "Are you still watching?" and the post-film card:
     *     they hold the focus and use their keys before this is asked; what reaches here goes back to
     *     the view system (focus moves inside them), but play / pause.
     *  3. The next-episode card (controls hidden): OK plays the next one now.
     *  4. The skip pill (controls hidden): OK skips.
     *  5. The scrub marker: OK seeks now.
     *  6. A channel number being typed: OK zaps now (more digits add to it).
     *  7. The remote's other keys: next / previous, CC, MENU, INFO, GUIDE, LAST, the digits.
     *  8. The pause screen, then the rules over the video (arrows, media keys, OK).
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // The guide and the last channels keep the keys they don't use, too.
        if (guideOpen || lastChannels != null) return super.onKeyDown(keyCode, event)
        val overlay = focusOverlayOpen()
        // 1. The loading cover and the error card: the remote moves between their pills (no seeking
        // or zapping behind them), OK presses the focused one, Back leaves. A page over the player
        // (the Sources page) keeps its own keys.
        if (!overlay && (coverFor != null || binding.error.isVisible)) {
            val focus = currentFocus
            // A dead live channel: nothing plays behind the error card, and the channel list can't
            // be reached from it. Up / Down (the pills are one row) and CH+ / CH- change channel, as
            // they did before the card had pills (only Back got away from it).
            val zapKey = when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> 1
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> -1
                else -> 0
            }
            if (zapKey != 0 && coverFor == null && binding.error.isVisible && current?.kind == Kind.LIVE &&
                !queueMode && channels.size > 1 && (focus == null || inPlayer(focus))
            ) {
                // Held: one channel, not one per key repeat.
                if (event.repeatCount == 0) zap(zapKey)
                return true
            }
            if (focus == null || inPlayer(focus)) when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    val onPills = if (binding.error.isVisible) binding.errorButtons.hasFocus() else binding.coverButtons.hasFocus()
                    if (onPills) return super.onKeyDown(keyCode, event)
                    // Focus dropped somewhere else (views changed under it): back onto the first pill.
                    if (binding.error.isVisible) focusError() else cover.focus()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN -> return true
            }
            return super.onKeyDown(keyCode, event)
        }
        // 2. A panel, list or card has the remote: its own keys (arrows move focus inside it).
        if (overlay) return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (event.repeatCount == 0) {
                    if (stillShown()) {
                        // Play answers "Are you still watching?" with Continue.
                        stillCard?.hide()
                        stillContinue()
                    } else togglePlayPause()
                }
                true
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> {
                player.pause()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
        val ok = isOkKey(keyCode)
        if (!controlsShown && partsReady()) {
            // 3. The next card: OK plays the next one now (its onPlay reads nextByKey).
            if (ok) {
                nextByKey = true
                val used = nextCard.onKey(event)
                nextByKey = false
                if (used) return true
            }
            // 4. The skip pill: OK skips.
            if (skipPill.onKey(event)) return true
        }
        // 5. The scrub marker: OK seeks there now.
        if (ok && partsReady() && scrubber.isActive) {
            if (event.repeatCount == 0) {
                scrubber.commit()
                syncParts()
            }
            return true
        }
        // 6. A channel number being typed: OK zaps now.
        if (ok && typedNumber.isNotEmpty()) {
            if (event.repeatCount == 0) commitNumber()
            return true
        }
        // 7. The remote's other keys.
        if (remoteKey(keyCode, event)) return true
        // 8. The pause screen goes on any key (OK and play start the film again).
        if (pauseShown && keyCode != KeyEvent.KEYCODE_BACK && keyCode !in VOLUME_KEYS) {
            hidePause()
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> togglePlayPause()
                else -> {
                    setControlsVisible(true)
                    binding.btnPlayPause.requestFocus()
                }
            }
            return true
        }
        // Live TV (TiviMate): OK the last channels (held: the controls), Left the channel list, Right the guide,
        // Up / Down zap, INFO the info bar. A live stream with no list (a single pasted link): the controls.
        val liveTv = liveChannel() && isLive()
        // Arrows act on the video only while the controls are hidden; with them up, they move focus.
        if (!controlsShown) when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val right = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                when {
                    liveTv -> if (event.repeatCount == 0) {
                        if (right) { if (!openGuide()) infoOrControls() } else if (!openChannels(null)) showControlsOnPlay()
                    }
                    // Films and episodes: the scrub marker (T40), one seek after the keys.
                    !isLive() -> {
                        scrubber.nudge(right, event.repeatCount, settings.seekStepMs)
                        syncParts()
                    }
                    else -> showControlsOnPlay()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                // Held: one channel, not one per key repeat (each opened a stream and its EPG).
                if (liveChannel() && channels.size > 1) {
                    if (event.repeatCount == 0) zap(if (keyCode == KeyEvent.KEYCODE_DPAD_UP) 1 else -1)
                } else showControlsOnPlay()
                return true
            }
        }
        when (keyCode) {
            // The marker moves (with the controls up, on the seek bar): one seek after the keys.
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND -> if (!isLive() && partsReady()) {
                scrubber.nudge(keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, event.repeatCount, settings.seekStepMs)
                if (controlsShown) updateProgress()
                syncParts()
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> player.play()
            // Stop: paused where it is (a stopped player has no stream to come back to).
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> player.pause()
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> if (event.repeatCount == 0) zap(1)
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> if (event.repeatCount == 0) zap(-1)
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> if (event.repeatCount == 0) togglePlayPause()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> when {
                controlsShown -> return super.onKeyDown(keyCode, event)
                // Live: when it is let go, or held (the controls).
                liveTv -> {
                    if (event.repeatCount == 0) okDown = true
                    else if (okDown && event.isLongPress) {
                        okDown = false
                        showControlsOnPlay()
                    }
                }
                // Held OK: one press, not a toggle per key repeat.
                event.repeatCount > 0 -> Unit
                isLive() -> showControlsOnPlay()
                // Films and episodes: OK pauses / plays at once (many remotes have no play key), and
                // the controls come up on play / pause; hiding them later brings the pause screen.
                else -> {
                    togglePlayPause()
                    showControlsOnPlay()
                    scheduleHide()
                }
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /** OK is down on a live channel and wasn't held. */
    private var okDown = false

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (okDown && isOkKey(keyCode)) {
            okDown = false
            if (!event.isCanceled && !controlsShown && !focusOverlayOpen() && liveChannel()) openLast()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun showControlsOnPlay() {
        setControlsVisible(true)
        if (controlsShown) binding.btnPlayPause.requestFocus()
    }

    /**
     * 7. The remote's other keys (T53): next / previous (episode or channel, once per press), CC
     * (subtitles off / on in the last language), MENU (Audio & subtitles), INFO (live: the info bar;
     * films: Stream info), GUIDE (live: the guide), LAST (live: Back to), digits (live: a
     * channel number). True: used.
     */
    private fun remoteKey(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                val delta = if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) 1 else -1
                if (first && canStep(delta)) {
                    hidePause()
                    zap(delta)
                }
                return true
            }
            KeyEvent.KEYCODE_CAPTIONS -> {
                if (first) toggleCaptions()
                return true
            }
            KeyEvent.KEYCODE_MENU -> {
                if (first) openTracks(null)
                return true
            }
            KeyEvent.KEYCODE_INFO -> {
                if (first) {
                    if (liveChannel()) {
                        val ch = current
                        if (partsReady() && infoBar.isShown) infoBar.hide() else if (ch != null) showInfoBarNow(ch)
                    } else {
                        hidePause()
                        showStreamInfo()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_GUIDE -> {
                if (!liveChannel()) return false
                if (first && !openGuide()) openChannels(null)
                return true
            }
            KeyEvent.KEYCODE_LAST_CHANNEL -> {
                if (!liveChannel()) return false
                if (first) backToLast()
                return true
            }
        }
        val digit = TvPlayerActions.digitOf(keyCode) ?: return false
        if (!liveChannel() || channels.size < 2) return false
        if (first) {
            hidePause()
            typeNumber(digit)
        }
        return true
    }

    // ── Window / PiP / lifecycle ────────────────────────────────────────────────

    private fun enterImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightNavigationBars = false // white handle over the video
            // Fully immersive (status + navigation hidden: no two-finger quick panel over the video)
            // with DEFAULT behaviour: on Android 12+ with gesture navigation, back works on the
            // first swipe even though the bars are hidden. (SHOW_TRANSIENT needed two swipes, and
            // keeping the nav bar visible let One UI's two-finger quick panel through.)
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersive()
    }

    private fun isInPip() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode

    // The TV player has no picture-in-picture: it isn't declared for it (TV manifest), and on a TV
    // that supports PiP, setting its params threw "Current activity does not support
    // picture-in-picture" at the first play. These stay as no-ops.
    private fun updatePipParams() = Unit

    override fun onPictureInPictureModeChanged(isInPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        if (isInPip) {
            setControlsVisible(false)
            binding.indicator.isVisible = false
            binding.banner.isVisible = false
        } else if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            // The user dismissed the PiP window.
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
        // Save here too: the screen we return to starts before our onStop runs.
        if (!isInPip()) saveProgress()
    }

    override fun onStart() {
        super.onStart()
        lineUp.start()
        app.torrentsIfStarted?.resumeStream()
        scanForTvs(active = false)
        handler.removeCallbacks(partsTick)
        handler.post(partsTick)
        handler.removeCallbacks(placeTick)
        handler.postDelayed(placeTick, PlayerRules.KEEP_PLACE_MS)
        second.run(true)
    }

    override fun onStop() {
        lineUp.stop()
        second.run(false)
        // The TV home screen's Continue watching follows (after the resume point is saved).
        com.fahadali.lumora.tv.TvWatchNext.sync(applicationContext, delayMs = 1500)
        handler.removeCallbacks(partsTick)
        handler.removeCallbacks(placeTick)
        // Nothing typed or waiting zaps behind a stopped player.
        cancelNumber()
        handler.removeCallbacks(infoFallback)
        mediaRouter.removeCallback(routeCallback)
        castListener?.let { l ->
            if (isFinishing) com.fahadali.lumora.player.cast.Casting.context(this)?.sessionManager
                ?.removeSessionManagerListener(l, com.google.android.gms.cast.framework.CastSession::class.java)
        }
        saveProgress()
        super.onStop()
        if (!isInPip()) {
            player.pause()
            liveHold.leave()
            // Not pulling a film nobody is watching.
            app.torrentsIfStarted?.pauseStream()
        }
        // Leaving for good: the media session goes before the player does (onDestroy).
        if (isFinishing) releaseSession()
    }

    private fun releaseSession() {
        session?.release()
        session = null
    }

    // -- Tracks / speed / sleep ----------------------------------------------------

    private val pickSubtitle = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) subtitles.attach(uri, null)
    }

    /** Dark frosted panel for every player menu (no white dialogs over the video). */
    private val sheet: TvPlayerSheet by lazy {
        TvPlayerSheet(
            binding.root as android.widget.FrameLayout,
            onOpened = {
                sheetOpener = currentFocus
                // Opened from the controls (a pill, or a panel that was) brings them back when it
                // closes; opened by a key over the video (INFO), the video stays as it was.
                val handOff = sheetHandOff
                sheetHandOff = null
                sheetWithControls = controlsShown || handOff != null
                sheetFocus = handOff ?: (currentFocus?.tag as? TvPlayerActions.Action)
                hidePause()
                setControlsVisible(false)
                // The error card steps aside while a panel (the sources) is over it.
                if (binding.error.isVisible) { binding.error.animate().cancel(); binding.error.alpha = 0f }
                syncParts()
            },
            // Back to all the buttons after a choice (no extra tap to reach the next setting);
            // they fade away on their own timer if nothing else is needed. With the error card or
            // the loading cover up, back to their pills instead (a pick may have started a source).
            onClosed = {
                handler.postDelayed({
                    if (!sheet.isOpen && !isFinishing) {
                        when {
                            binding.error.isVisible -> {
                                sheetOpener = null
                                binding.error.animate().alpha(1f).setDuration(150).start()
                                focusError()
                            }
                            coverFor != null -> {
                                sheetOpener = null
                                cover.focus()
                            }
                            sheetWithControls -> {
                                setControlsVisible(true)
                                val back = sheetOpener?.takeIf { it.isAttachedToWindow && it.isShown }
                                    ?: sheetFocus?.let(::pillView) ?: binding.btnPlayPause
                                sheetOpener = null
                                back.requestFocus()
                            }
                            else -> sheetOpener = null
                        }
                    }
                    if (!isFinishing) syncParts()
                }, 230)
            },
        )
    }

    /** What had focus when a panel opened. */
    private var sheetOpener: android.view.View? = null

    /**
     * Quality: Auto (adaptive) or a fixed rendition. Lists every video rendition the stream
     * offers (HLS/DASH ladders), best first, as "1080p · 5.2 Mbps".
     */
    /**
     * The usual name for a video size. Films are often cropped to scope (1920×804), so go by width
     * first: 1920 wide is "1080p" whatever the height.
     */
    private fun qualityHeight(w: Int, h: Int): Int {
        if (w <= 0 || h <= 0) return maxOf(h, 0)
        val long = maxOf(w, h)
        val short = minOf(w, h)
        return when {
            long >= 3400 -> 2160
            long >= 2400 -> 1440
            long >= 1800 -> 1080
            long >= 1200 -> 720
            long >= 900 -> maxOf(540, short)
            else -> short
        }
    }

    private fun qualityName(w: Int, h: Int): String? {
        val q = qualityHeight(w, h)
        return when {
            q <= 0 -> null
            q >= 2160 -> "4K"
            else -> "${q}p"
        }
    }

    private fun showQuality() {
        data class Q(val label: String, val group: Tracks.Group?, val index: Int, val height: Int)
        val options = ArrayList<Q>()
        for (g in player.currentTracks.groups) {
            if (g.type != C.TRACK_TYPE_VIDEO) continue
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val h = qualityHeight(f.width, f.height)
                val name = qualityName(f.width, f.height) ?: getString(R.string.track_n, i + 1)
                val fps = f.frameRate.takeIf { it > 30f }?.let { " ${it.toInt()}fps" }.orEmpty()
                val rate = f.bitrate.takeIf { it > 0 }?.let { "  ·  %.1f Mbps".format(java.util.Locale.US, it / 1_000_000f) }.orEmpty()
                options += Q(name + fps + rate, g, i, h)
            }
        }
        if (options.isEmpty()) {
            showBanner(getString(R.string.quality_single))
            return
        }
        options.sortByDescending { it.height }
        val playing = player.videoFormat?.let { qualityHeight(it.width, it.height) } ?: 0
        val auto = !player.trackSelectionParameters.overrides.keys.any { it.type == C.TRACK_TYPE_VIDEO }
        val playingName = player.videoFormat?.let { qualityName(it.width, it.height) }.orEmpty()
        val labels = listOf(getString(R.string.quality_auto, playingName)) + options.map { it.label }
        val checked = if (auto) 0 else 1 + options.indexOfFirst { it.group!!.isTrackSelected(it.index) }.coerceAtLeast(0)
        sheet.list(getString(R.string.quality), labels, checked, back = { showMore(TvPlayerActions.MoreItem.QUALITY) }) { i ->
            val b = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            if (i > 0) {
                val o = options[i - 1]
                b.setOverrideForType(TrackSelectionOverride(o.group!!.mediaTrackGroup, o.index))
            }
            player.trackSelectionParameters = b.build()
            showBanner(labels[i].substringBefore("  ·"))
        }
    }

    private val subtitles: TvSubtitleController by lazy {
        TvSubtitleController(
            this, player, binding.playerView.subtitleView, pickSubtitle, sheet,
            // The stream as it plays now (after the HLS fallback too), with these files.
            onOwnLook = { on ->
                ownLook.wanted = on
                settings.prefs.edit().putBoolean(KEY_OWN_LOOK, on).apply()
                wearLook()
            },
            rebuild = { subs -> (resolved?.takeIf { isStremio } ?: current)?.let { sources.create(it, playlistUserAgent, triedHlsFallback, subs, ownLook) } },
        )
    }

    // ── Brightness boost (dark / badly tone-mapped files) ──

    /** Index into [BOOST_STEPS]; remembered across videos. */
    private var boostLevel = 0

    private fun showBoost() {
        val labels = BOOST_STEPS.mapIndexed { i, (name, _) -> if (i == 0) getString(R.string.off) else name }
        sheet.list(getString(R.string.boost), labels, boostLevel) { i ->
            boostLevel = i
            settings.prefs.edit().putInt(KEY_BOOST, i).apply()
            applyBoost()
            showBanner(if (i == 0) getString(R.string.boost_off) else getString(R.string.boost_on, BOOST_STEPS[i].first))
        }
    }

    /**
     * Lifts the picture with a GPU effect: exposure gain (shadows and mid-tones up) and a touch less
     * contrast so highlights don't clip hard. Off = no effect pipeline at all.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun applyBoost() {
        val gain = BOOST_STEPS.getOrNull(boostLevel)?.second ?: 1f
        if (gain <= 1f) {
            if (boostApplied) { player.setVideoEffects(emptyList()); boostApplied = false }
            return
        }
        val exposure = object : androidx.media3.effect.RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean) = floatArrayOf(
                gain, 0f, 0f, 0f,
                0f, gain, 0f, 0f,
                0f, 0f, gain, 0f,
                0f, 0f, 0f, 1f,
            )
        }
        player.setVideoEffects(listOf(exposure, androidx.media3.effect.Contrast(-(gain - 1f) * 0.25f)))
        boostApplied = true
    }

    private var boostApplied = false

    /** The film's own chapters (its file's); empty: none, or not read yet. */
    private var chapters: List<com.fahadali.lumora.player.Chapter> = emptyList()
    private var chaptersJob: Job? = null
    /** The address of what plays (a source's own link). */
    private var playingUrl: String? = null

    private fun chapterName(i: Int): String? = chapters.getOrNull(i)?.let { it.name ?: getString(R.string.chapter_n, i + 1) }

    private fun chapterAt(ms: Long): String? = chapterName(com.fahadali.lumora.player.Chapters.at(chapters, ms))

    /** Reads [target]'s chapters once the film runs with something in hand, so it never competes with the start. */
    private fun findChapters(target: ChannelEntity) {
        playingUrl = target.url
        lineUp.film(target.url)
        chaptersJob?.cancel()
        chapters = emptyList()
        binding.seekBar.foreground = null
        if (partsReady()) scrubber.cuts = emptyList()
        val bytes = TvChapters.bytes(target.url, isStremio, sources, sources.headersOf(target, playlistUserAgent)) ?: return
        chaptersJob = lifecycleScope.launch {
            while (!firstFrameShown || player.duration <= 0 || player.totalBufferedDuration < minOf(10_000L, player.duration - placeNow() - 1000)) kotlinx.coroutines.delay(1000)
            val found = TvChapters.read(bytes).filter { it.startMs < player.duration }
            if (found.size < 2) return@launch
            chapters = found
            val cuts = com.fahadali.lumora.player.Chapters.cuts(found, player.duration)
            val d = resources.displayMetrics.density
            binding.seekBar.foreground = TvChapters.Cuts(cuts, 2 * d, 8 * d)
            if (partsReady()) {
                scrubber.cuts = cuts
                scrubber.chapterAt = ::chapterAt
            }
        }
    }

    /** More › Chapters: OK goes there. */
    private fun showChapters() {
        val at = com.fahadali.lumora.player.Chapters.at(chapters, placeNow())
        val list = chapters
        sheet.list(getString(R.string.chapters), list.mapIndexed { i, c -> "${formatTime(c.startMs)}  ·  ${chapterName(i)}" }, at, back = { showMore(TvPlayerActions.MoreItem.CHAPTERS) }) { i ->
            player.seekTo(list[i].startMs)
        }
    }

    private fun showSpeed() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val checked = speeds.indexOfFirst { it == player.playbackParameters.speed }.let { if (it < 0) 2 else it }
        sheet.list(getString(R.string.playback_speed), speeds.map { getString(R.string.tv_r3pl_speed, TvPlayerActions.speedText(it)) }, checked, back = { showMore(TvPlayerActions.MoreItem.SPEED) }) { i ->
            player.setPlaybackSpeed(speeds[i])
            showBanner(getString(R.string.tv_r3pl_speed, TvPlayerActions.speedText(speeds[i])))
        }
    }

    /** More › Sleep timer (T52): Off or minutes; while it runs More says how many are left. */
    private fun showSleepTimer() {
        val minutes = intArrayOf(0, 15, 30, 45, 60, 90, 120)
        val labels = minutes.map { if (it == 0) getString(R.string.off) else getString(R.string.minutes_n, it) }
        sheet.list(getString(R.string.sleep_timer), labels, if (sleepAt == null) 0 else -1, back = { showMore(TvPlayerActions.MoreItem.SLEEP_TIMER) }) { i ->
                handler.removeCallbacks(sleepRunnable)
                sleepAt = null
                if (minutes[i] > 0) {
                    val ms = minutes[i] * 60_000L
                    sleepAt = System.currentTimeMillis() + ms
                    handler.postDelayed(sleepRunnable, ms)
                    showBanner(getString(R.string.sleep_timer_on, minutes[i]))
                }
            }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopWatchingUnder()
        otherSound.stop()
        evenSound.stop()
        // The session talks to the player: released first (T53).
        releaseSession()
        tallyClock.stop()
        player.release()
        liveHold.leave()
        ownLook.release()
        // Leaving the player: drop the torrent and its downloaded data (also one whose source
        // failed and was forgotten; the TV app has no downloads to keep).
        if (isFinishing) app.torrentsIfStarted?.stop()
        super.onDestroy()
    }

    companion object {
        /** The paused screen names this many of the cast. */
        private const val PAUSE_CAST = 4
        /** Kept free beyond a torrent's own size before the engine may stream it. */
        private const val TORRENT_SPARE_BYTES = 512L * 1024 * 1024
        /** The film ended on its post-play card: it stays this long (from the last key), then the player closes. */
        private const val POST_PLAY_HOLD_MS = 30_000L
        /** The zap's info bar waits this long for the channel's guide (then shows without it). */
        private const val INFO_WAIT_MS = 400L
        /** A channel number no longer number can follow zaps this soon (long enough to read it). */
        private const val NUMBER_SHOWN_MS = 450L
        /** The channel list closing after a key (its slide): looked at again this soon. */
        private const val DRAWER_CHECK_MS = 300L
        /** Live TV's guide: what's on now and next in the coming hours. */
        private const val GUIDE_WINDOW_MS = 6 * 60 * 60 * 1000L
        /** The live Sources list's note rows: an addon that didn't answer ("failed:<manifest url>"). */
        private const val ROW_FAILED = "failed:"
        /** The controls' pills: 48dp tall; "Back to <channel>" at most this wide (the row fits the safe area). */
        private const val PILL_H_DP = 48
        private const val LAST_PILL_MAX_DP = 180
        private const val PILL_GAP_DP = 10
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        /** Where to start, over what is remembered (TvFromPhone). */
        internal const val EXTRA_START_AT = "start_at"
        private const val EXTRA_CHANNEL_ID = "channel_id"
        private const val EXTRA_GROUP = "group"
        private const val EXTRA_FAVORITES = "favorites"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_QUEUE_URLS = "queue_urls"
        private const val EXTRA_SHUFFLED = "queue_shuffled"
        private const val EXTRA_QUEUE_STREAMS = "queue_streams"
        private const val EXTRA_LINK_URLS = "link_urls"
        private const val EXTRA_LINK_NAMES = "link_names"
        private const val EXTRA_LINK_UA = "link_ua"
        private const val EXTRA_LINK_REF = "link_ref"
        private const val EXTRA_LINK_HEADERS = "link_headers"
        private const val EXTRA_LINK_DRM_TYPE = "link_drm_type"
        private const val EXTRA_LINK_DRM_KEY = "link_drm_key"
        private const val EXTRA_LINK_MANIFEST = "link_manifest"
        private const val EXTRA_QUEUE_TITLES = "queue_titles"
        private const val EXTRA_QUEUE_SUBTITLES = "queue_subtitles"
        private const val EXTRA_START_INDEX = "start_index"
        private const val EXTRA_QUEUE_POSTERS = "queue_posters"
        private const val EXTRA_QUEUE_DETAILS = "queue_details"

        private const val MAX_RETRIES = 3
        /** Error clips in a row before the error card and the sources instead of the next try. */
        private const val MAX_CLIP_SKIPS = 3
        private val EXPIRED_CODES = setOf(401, 403, 404, 410)
        /** Live and buffering this long after it had played: another feed (LiveRescue). */
        private const val STALL_MS = 8_000L
        /** Playing well this long: every feed may be tried again by a later rescue. */
        private const val GOOD_PLAY_MS = 60_000L
        /** How long a start waits for the addons' subtitles to go in with the stream. */
        private const val AUTO_SUBS_WAIT_MS = 1_500L
        /** And for its first bytes: packed or plain. */
        private const val AUTO_ZIP_WAIT_MS = 2_500L
        /** The addons' subtitles turn on by themselves (Settings; the phone's key, default on). */
        private const val KEY_SUBTITLES_AUTO = "subtitles_auto"
        /** Settings: the picture while moving along the film. */
        const val KEY_SEEK_PREVIEW = "tv_seek_preview"
        /** Settings › Skip intros automatically (the phone's key), and how close to its start one must be reached. */
        const val KEY_SKIP_AUTO = "skip_intros_auto"
        private const val AUTO_SKIP_WINDOW_MS = 4_000L
        /** "This TV can't play this format". */
        private val FORMAT_ERRORS = setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        )
        /** The loading cover's track: the source search fills up to here, a pick to the next mark,
         *  a torrent's opening to the one after; the player's buffer fills the rest. */
        private const val COVER_SEARCH_SHARE = 0.3f
        private const val COVER_PICKED = 0.35f
        private const val COVER_OPENED = 0.85f
        private const val COVER_TICK_MS = 250L
        /** The player starts once this much video is buffered (bufferForPlaybackMs in onCreate). */
        private const val COVER_START_BUFFER_MS = 1_500
        /** One short fade for the controls and the pause screen (no stagger). */
        private const val CONTROLS_FADE_MS = 180L
        private const val PAUSE_FADE_MS = 200L
        /** The TV's own keys: never swallowed by the pause screen. */
        private val VOLUME_KEYS = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)
        /** The same setting as the phone's player. */
        private const val KEY_OWN_LOOK = "sub_own_look"
        private const val KEY_BOOST = "player_boost"
        /** Label to exposure gain. */
        private val BOOST_STEPS = listOf("Off" to 1f, "+15%" to 1.15f, "+30%" to 1.3f, "+50%" to 1.5f, "+75%" to 1.75f)
        private const val CONTROLS_TIMEOUT_MS = 4000L
        private const val PAUSED_CONTROLS_TIMEOUT_MS = 5_000L
        private const val ZAP_THRESHOLD = 0.2f

        private val HLS_FALLBACK_ERRORS = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        )


        fun intent(
            context: Context,
            playlistId: Long,
            channelId: Long,
            kind: String,
            group: String?,
            favoritesOnly: Boolean,
        ) = Intent(context, TvPlayerActivity::class.java)
            .putExtra(EXTRA_PLAYLIST_ID, playlistId)
            .putExtra(EXTRA_CHANNEL_ID, channelId)
            .putExtra(EXTRA_KIND, kind)
            .putExtra(EXTRA_GROUP, group)
            .putExtra(EXTRA_FAVORITES, favoritesOnly)

        /** Play pasted links (see LinkParser) as a zappable list of live channels. */
        fun linksIntent(context: Context, entries: List<com.fahadali.lumora.data.m3u.M3uEntry>, startIndex: Int = 0) =
            Intent(context, TvPlayerActivity::class.java)
                .putExtra(EXTRA_PLAYLIST_ID, -1L)
                .putExtra(EXTRA_LINK_URLS, entries.map { it.url }.toTypedArray())
                .putExtra(EXTRA_LINK_NAMES, entries.map { it.name }.toTypedArray())
                .putExtra(EXTRA_LINK_UA, entries.map { it.userAgent.orEmpty() }.toTypedArray())
                .putExtra(EXTRA_LINK_REF, entries.map { it.referrer.orEmpty() }.toTypedArray())
                .putExtra(EXTRA_LINK_HEADERS, entries.map { e -> e.headers.entries.joinToString("\n") { "${it.key}: ${it.value}" } }.toTypedArray())
                .putExtra(EXTRA_LINK_DRM_TYPE, entries.map { it.drmType.orEmpty() }.toTypedArray())
                .putExtra(EXTRA_LINK_DRM_KEY, entries.map { it.drmKey.orEmpty() }.toTypedArray())
                .putExtra(EXTRA_LINK_MANIFEST, entries.map { it.manifestType.orEmpty() }.toTypedArray())
                .putExtra(EXTRA_START_INDEX, startIndex)

        fun queueIntent(
            context: Context,
            playlistId: Long,
            items: List<QueueItem>,
            startIndex: Int,
            streams: Map<String, StreamItem> = emptyMap(),
            /** [items] are in a random order ("Any episode"). */
            shuffled: Boolean = false,
        ) = Intent(context, TvPlayerActivity::class.java)
                .putExtra(EXTRA_SHUFFLED, shuffled)
                .putExtra(EXTRA_QUEUE_STREAMS, items.map { q -> streams[q.url]?.let { com.google.gson.Gson().toJson(it) }.orEmpty() }.toTypedArray())
                .putExtra(EXTRA_PLAYLIST_ID, playlistId)
                .putExtra(EXTRA_QUEUE_URLS, items.map { it.url }.toTypedArray())
                .putExtra(EXTRA_QUEUE_TITLES, items.map { it.title }.toTypedArray())
                .putExtra(EXTRA_QUEUE_SUBTITLES, items.map { it.subtitle }.toTypedArray())
                .putExtra(EXTRA_QUEUE_POSTERS, items.map { it.poster.orEmpty() }.toTypedArray())
                .putExtra(EXTRA_QUEUE_DETAILS, items.map { it.detailsChannelId ?: -1L }.toLongArray())
                .putExtra(EXTRA_START_INDEX, startIndex)

        private fun formatTime(ms: Long): String {
            if (ms < 0 || ms == C.TIME_UNSET) return "--:--"
            val s = ms / 1000
            return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
        }
    }
}

/**
 * A soft dark corner: an elliptical radial shade from one corner of its view, fading to nothing at
 * the view's far edges, so it never shows a hard line (behind the clock, under the pause text).
 * [reachX] / [reachY]: the ellipse's size against the view's (above 1 reaches past it, still fading).
 * Drawn as one rect fill; its view's alpha animates it with no offscreen layer.
 */
private class CornerShade(
    private val right: Boolean,
    private val bottom: Boolean,
    private val strength: Float,
    private val reachX: Float = 1f,
    private val reachY: Float = 1f,
) : android.graphics.drawable.Drawable() {
    private val paint = android.graphics.Paint()
    private var shader: android.graphics.Shader? = null
    private var alphaValue = 255

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        super.onBoundsChange(bounds)
        val rx = bounds.width() * reachX
        val ry = bounds.height() * reachY
        if (rx <= 0f || ry <= 0f) {
            shader = null
            return
        }
        fun a(f: Float) = (f * strength * 255).toInt().coerceIn(0, 255) shl 24
        // A unit circle at the corner, stretched to the ellipse.
        shader = android.graphics.RadialGradient(
            0f, 0f, UNIT,
            intArrayOf(a(1f), a(0.62f), a(0.22f), 0),
            floatArrayOf(0f, 0.4f, 0.75f, 1f),
            android.graphics.Shader.TileMode.CLAMP,
        ).apply {
            setLocalMatrix(android.graphics.Matrix().apply {
                setScale(rx / UNIT, ry / UNIT)
                postTranslate(
                    (if (right) bounds.right else bounds.left).toFloat(),
                    (if (bottom) bounds.bottom else bounds.top).toFloat(),
                )
            })
        }
    }

    override fun draw(canvas: android.graphics.Canvas) {
        val s = shader ?: return
        // Set every time (a reused paint keeps what the last draw left on it).
        paint.reset()
        paint.isDither = true
        paint.shader = s
        paint.alpha = alphaValue
        canvas.drawRect(bounds, paint)
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT

    private companion object {
        const val UNIT = 100f
    }
}
