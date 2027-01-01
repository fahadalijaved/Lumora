package com.fahadali.lumora.player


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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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
import com.fahadali.lumora.databinding.ActivityPlayerBinding
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.WatchProgressEntity
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.fahadali.lumora.data.xtream.XtreamClient
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.key
import com.fahadali.lumora.data.stremio.sameAs
import com.fahadali.lumora.data.stremio.StreamItem
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.player.PlayerActions.Id as ActionId
import com.fahadali.lumora.player.controls.PlayerControlsListener
import com.fahadali.lumora.player.controls.PlayerControlsState
import com.fahadali.lumora.player.controls.PlayerIcons
import com.fahadali.lumora.player.controls.PlayerNotice
import com.fahadali.lumora.player.controls.setPlayerControls
import com.fahadali.lumora.player.overlays.CoverField
import com.fahadali.lumora.player.overlays.PlayerOverlaysListener
import com.fahadali.lumora.player.overlays.PlayerOverlaysState
import com.fahadali.lumora.player.overlays.RecapUi
import com.fahadali.lumora.player.overlays.SleepAtPicker
import com.fahadali.lumora.player.overlays.StillWatchingUi
import com.fahadali.lumora.player.overlays.TimerBar
import com.fahadali.lumora.player.overlays.TonightUi
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.lumen.Roles
import coil3.imageLoader
import coil3.toBitmap
import coil3.request.target
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity(), GestureLayer.Listener, com.fahadali.lumora.ui.m3e.settings.OverVideo {

    private lateinit var binding: ActivityPlayerBinding
    private lateinit var player: ExoPlayer
    private lateinit var sources: StreamSourceFactory
    private val repo by lazy { app.repository }
    private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val handler = Handler(Looper.getMainLooper())
    /**
     * Lumora (docs/DESIGN_IDENTITY.md "As built" E, B.8): the player wears the title's palette. Its
     * [LumenHost] (the player owns it) holds the palette, [art] the art roles on screen now (the
     * player is dark in both themes; mid-fade, the blend). Without a title's colours (a live
     * channel, no art, Living art off) it is ArtPalette.system: One UI's accent, where the player
     * used to show PlayerSheet.ACCENT's fixed blue. The seek bar, the loading line, the panels, the
     * action discs, the cards and the tabletop deck all repaint from it ([applyArt]).
     */
    private val lumen by lazy { LumenHost.of(this) }
    private lateinit var art: Roles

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

    /** This item's source is picked afresh (Play with "Play the best source"): its memory is skipped. */
    private var freshUrl: String? = null
    private var lastStream: StreamItem? = null
    /** Switching source mid-film: carry on from here. */
    private var pendingSeekMs: Long? = null
    /**
     * Where this item's stream was started (its resume point), how long the title ran last time,
     * and the error clips skipped in a row for a title: what [playingErrorClip] works with.
     */
    private var startedAtMs: Long? = null
    private var expectedRun: Pair<String, Long>? = null
    private var clipSkips: Pair<String, Int>? = null
    /** What's actually playing (for Stremio titles: the resolved stream, not the title key). */
    private var resolved: ChannelEntity? = null
    private val isStremio get() = current?.url?.startsWith("stremio:") == true
    /** This queue's Stremio profile (its addons, sign-in, remembered sources). */
    private val stremioRepo get() = app.stremioFor(playlistId)
    private val settings by lazy { app.settings }

    private var queueMode = false
    private var xtream: XtreamClient? = null
    private var epgJob: Job? = null

    private var retries = 0
    private var triedHlsFallback = false
    private var resizeModeIndex = 0
    private var volumeLevel = 0f
    private var seekPreviewMs: Long? = null

    /** The on-video controls' state (M3E, player/controls): the overlay reads it, this writes it. */
    private val controlsUi = PlayerControlsState()
    /**
     * Everything else over the picture (M3E, player/overlays: the loading cover, buffering, the
     * HUDs, audio-only, the ripple, the last lines said, the recap, "Still watching?", tonight's
     * limit), composed with the controls in one ComposeView: this writes it.
     */
    private val overlays = PlayerOverlaysState()
    /** The controls are up (or coming up); false: going or gone. */
    private var controlsShown = false
    /** The error / no-source card is up. */
    private var errorShown = false
    /** What the error card says: set just before [setErrorShown]. */
    private var errorText = ""

    // Never while a finger is on the seek bar: hiding disposed the slider before the lift, so it
    // never seeked and stayed "scrubbing" (the bar froze). The lift's onSeek schedules the hide.
    private val hideControls = Runnable { if (!controlsUi.seek.scrubbing) setControlsVisible(false) }
    private val hideIndicator = Runnable {
        overlays.indicator = null
        overlays.levelShown = false
    }
    /** The player's notice ("Reconnecting…", the zap line…): drawn by the controls overlay (M3, the title's scheme). */
    private val notice = PlayerNotice()
    private val hideBanner = Runnable { notice.hide() }
    private val progressTick = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enterImmersive()
        // Lumora: the colours start as the system's (or the title's at once, set in play()).
        art = lumen.frame().art
        lumen.addListener(onLumen)
        // Yesterday's palettes, when the player is the first screen of this process (a restore).
        PaletteStore.preload(this)

        sources = StreamSourceFactory(this, app.http)
        val bufferMs = settings.bufferSeconds * 1000
        // Even sound sits in the audio sink (dialogue, night, levelled channels: EvenSound).
        sound = evenSound.output()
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
                    .setBufferDurationsMs((bufferMs / 2).coerceAtLeast(2_500), bufferMs.coerceAtLeast(5_000), START_BUFFER_MS, 3_000)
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
        // Media buttons (Galaxy Buds double-tap, a watch, a headset) reach the app that owns a
        // MediaSession; without one they went wherever Android last had a session. Next / Previous
        // are offered only when there IS a neighbour, and change channel or episode.
        mediaSession = runCatching {
            androidx.media3.session.MediaSession.Builder(this, sessionPlayer)
                .setId("lumora-player")
                .setSessionActivity(
                    android.app.PendingIntent.getActivity(
                        this, 0,
                        Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                )
                .build()
        }.onFailure { android.util.Log.w("Lumora-Player", "no media session", it) }.getOrNull()
        setPlayIcon(player.playWhenReady)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(settings.audioLanguage)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !settings.subtitlesOn)
            .apply { if (settings.subtitlesOn) setPreferredTextLanguage(settings.subtitleLanguage) }
            .build()
        resizeModeIndex = defaultAspectIndex(resources.configuration)
        AspectMode.follow(binding.playerView) { AspectMode.from(resizeModeIndex) }
        binding.root.post { applyAspect() }
        binding.playerView.player = player
        boostLevel = settings.prefs.getInt(KEY_BOOST, 0).coerceIn(0, BOOST_STEPS.lastIndex)
        if (boostLevel > 0) applyBoost()
        liftSubtitlesOutOfVideo()
        ownLook.wanted = settings.prefs.getBoolean(KEY_OWN_LOOK, true)
        binding.playerView.findViewById<android.view.ViewGroup>(androidx.media3.ui.R.id.exo_content_frame)?.let { ownLook.attach(player, it) }
        binding.gestureLayer.listener = this
        subtitles // apply the saved subtitle look
        // The picture's size decides the subtitles' (see updateSubtitleScale): a new shape, a fold,
        // another video size all lay the picture's frame out again.
        val sizeWatch = android.view.View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) binding.playerView.post { updateSubtitleScale() }
        }
        binding.playerView.addOnLayoutChangeListener(sizeWatch)
        binding.playerView.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_content_frame)?.addOnLayoutChangeListener(sizeWatch)

        setupControls()
        drawer = ChannelDrawer(
            binding.panelSlot, lifecycleScope, nowPlaying, drawerCatalog,
            onPick = { pick -> if (pickingSound) soundPicked(pick) else pickFromDrawer(pick) },
            onClosed = { picked ->
                pickingSound = false
                drawerClosed(picked)
            },
        )
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    // Locked: Back does nothing but show the way out (the unlock button).
                    locked -> showUnlock()
                    sheet.isOpen -> sheet.close()
                    ::drawer.isInitialized && drawer.isOpen -> drawer.close()
                    else -> finish()
                }
            }
        })
        load(intent)
        watchPosture()
        // The parental PIN, asked for to watch past tonight's limit.
        supportFragmentManager.setFragmentResultListener(com.fahadali.lumora.ui.settings.PinDialog.KEY_RESULT, this) { _, b ->
            if (b.getString(com.fahadali.lumora.ui.settings.PinDialog.RESULT_EVENT) == com.fahadali.lumora.ui.settings.PinDialog.EVENT_UNLOCKED &&
                b.getString(com.fahadali.lumora.ui.settings.PinDialog.RESULT_PURPOSE) == PIN_TONIGHT) allowTonight()
        }
        // Sleep timer › At a time…: the kit's fold-safe time picker answers here (also after a fold
        // recreated this activity while it was up).
        supportFragmentManager.setFragmentResultListener(SleepAtPicker.REQUEST, this) { _, b ->
            val (hour, minute) = SleepAtPicker.picked(b) ?: return@setFragmentResultListener
            armBedtime(BedtimeController.Mode.At(hour, minute))
        }
    }

    private lateinit var drawer: ChannelDrawer

    /**
     * The playlist list the channels come from (its group, its favorites or all of it), for the
     * channel list's group switch (R3-06, P66). Null: a list with no groups of its own (pasted
     * links, an event's feeds) or a queue.
     */
    private var zapKey: ChannelDrawer.ListKey? = null

    /** The channel list's other lists: this playlist's groups as the user keeps them, its favorites, all. */
    private val drawerCatalog = object : ChannelDrawer.Catalog {
        override suspend fun groups(): ChannelDrawer.Groups {
            val pid = playlistId
            val hide = settings.hideAdult
            val groups = repo.observeGroups(pid, Kind.LIVE, hide).first()
            val favorites = repo.observeFavoriteCount(pid, Kind.LIVE).first()
            val all = repo.observeGroups(pid, Kind.LIVE, hide).first().sumOf { it.count }
            return ChannelDrawer.Groups(groups, favorites, all)
        }

        override suspend fun channels(key: ChannelDrawer.ListKey): List<ChannelEntity> =
            if (key == ChannelDrawer.ListKey.LAST) repo.observeRecentChannels(playlistId).first().filter { it.kind == Kind.LIVE }.take(LAST_CHANNELS)
            else repo.channelsForZapping(playlistId, Kind.LIVE, key.group, key.favoritesOnly)
    }

    /**
     * A channel picked in the list. From another group, that group becomes the zapping list (prev /
     * next, the numbers, Last channel when the one before is in it) and the intent remembers it, so
     * Back to live and a restore come back to it.
     */
    private fun pickFromDrawer(p: ChannelDrawer.Pick) {
        // The last channels are a way to a channel, not a list to zap through: it goes on in all of them.
        if (p.key == ChannelDrawer.ListKey.LAST) {
            val pick = p.list.getOrNull(p.index) ?: return
            lifecycleScope.launch {
                val all = repo.channelsForZapping(playlistId, Kind.LIVE, null, false)
                val at = all.indexOfFirst { it.url == pick.url }
                // In a hidden group: its own group is the list then.
                if (at >= 0) return@launch pickFromDrawer(ChannelDrawer.Pick(all, at, ChannelDrawer.ListKey.ALL))
                val own = repo.channelsForZapping(playlistId, Kind.LIVE, pick.groupTitle, false)
                own.indexOfFirst { it.url == pick.url }.takeIf { it >= 0 }?.let { pickFromDrawer(ChannelDrawer.Pick(own, it, ChannelDrawer.ListKey(pick.groupTitle, false))) }
            }
            return
        }
        if (p.list !== channels) {
            val playingId = current?.id
            val previousId = channels.getOrNull(previousIndex)?.id
            channels = p.list
            // -1 while the one on isn't in the new list: the jump below moves on from nothing.
            index = p.list.indexOfFirst { it.id == playingId }
            // Last channel: the same channel's place in the new list (gone when it isn't in it).
            previousIndex = previousId?.let { id -> p.list.indexOfFirst { it.id == id } } ?: -1
            zapKey = p.key
            p.key?.let { k -> intent.putExtra(EXTRA_GROUP, k.group).putExtra(EXTRA_FAVORITES, k.favoritesOnly) }
            p.list.getOrNull(p.index)?.let { intent.putExtra(EXTRA_CHANNEL_ID, it.id) }
            actionsKey = null
            if (index == p.index) {
                // The one on, picked again from its place in the new list: nothing to start.
                updateQueueButtons()
                updateActions()
                if (tabletop) refreshDeck(force = true)
                return
            }
        }
        jumpTo(p.index)
    }

    /**
     * The list went away. With keys in use (a keyboard, a remote), the controls come back with focus
     * on Channels, where it opened from.
     */
    private fun drawerClosed(@Suppress("UNUSED_PARAMETER") picked: Boolean) {
        if (binding.root.isInTouchMode || isFinishing || locked || stillWatchingFor != null || isInPip()) return
        setControlsVisible(true)
        // Once the actions have risen in (the overlay asks a frame after they're laid out).
        handler.postDelayed({ if (controlsShown && !binding.root.isInTouchMode) controlsUi.focusAction(ActionId.CHANNELS) }, FOCUS_BACK_MS)
    }

    private val evenSound by lazy { EvenSound(this) }
    private lateinit var sound: EvenSound.Output
    private val nowPlaying by lazy {
        com.fahadali.lumora.ui.common.NowPlaying(lifecycleScope, app.epg, { playlistId }) {
            if (::drawer.isInitialized) drawer.refresh()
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

    // ── Stream badges (R3-06, P61): what is really playing, under the title ──

    /** What the badges last said, joined; an ABR step that changes nothing rebuilds nothing. */
    private var badgesKey: String? = null
    /**
     * This start's stream is in the player (set with it in [play]): until then its formats are the
     * last stream's, which may still be playing while another source is looked for.
     */
    private var badgesLive = false

    /** None until this stream's tracks are in: a source switch never shows the old stream's. */
    private fun clearStreamBadges() {
        badgesLive = false
        badgesKey = null
        controlsUi.badges = null
        controlsUi.badgesDescription = null
    }

    /**
     * The top bar's line of what's playing, from the formats in the player, not the addon's release
     * text: "4K · HDR10 · 5.1 · Atmos · Torrentio" (PlayerRules.streamBadges' words joined as meta
     * text, never boxes; the addon is last, the first to be cut off). None for live TV, nor before
     * this item's stream is in. On every track or size change, rebuilt only when the words change.
     */
    private fun refreshStreamBadges() {
        val ch = current
        // Once it's on (its first frame, or READY for sound only): before that the renderers can
        // still hold the last stream's formats, and the row would fill in two steps.
        val mine = ch != null && badgesLive && firstFrameShown && sourceSetFor == ch.url && (coverFor == null || coverMedia)
        val words = if (!mine || ch == null) emptyList() else {
            val live = ch.kind == Kind.LIVE || player.isCurrentMediaItemLive
            val v = player.videoFormat ?: selectedVideo()
            val a = selectedAudio() ?: player.audioFormat
            val addon = pickedStreams[ch.url]?.takeIf { isStremio && !isLocal(it) }?.addonName
            PlayerRules.streamBadges(
                live,
                v?.let { f ->
                    PlayerRules.VideoFacts(
                        f.width, f.height, f.sampleMimeType, f.codecs,
                        f.colorInfo?.colorTransfer ?: -1, f.colorInfo?.hdrStaticInfo != null,
                    )
                },
                a?.let { f -> PlayerRules.AudioFacts(f.channelCount, f.sampleMimeType, f.codecs) },
                addon,
            )
        }
        val key = words.joinToString("|")
        if (key == badgesKey) return
        badgesKey = key
        controlsUi.badges = if (words.isEmpty()) null else words.joinToString(" \u00B7 ")
        controlsUi.badgesDescription = if (words.isEmpty()) null else getString(R.string.r3p_badges_desc, words.joinToString(", "))
    }

    /** The video track chosen now (before the renderer has a format of its own). */
    private fun selectedVideo(): androidx.media3.common.Format? = player.currentTracks.groups
        .filter { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
        .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let(g::getTrackFormat) }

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

    private fun showStreamInfo() {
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
                        f.channelCount == 2 -> getString(R.string.audio_stereo)
                        f.channelCount == 1 -> getString(R.string.audio_mono)
                        else -> null
                    },
                    f.sampleRate.takeIf { it > 0 }?.let { "${it / 1000.0} kHz".replace(".0 ", " ") },
                    kbps(f.bitrate),
                ).joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { getString(R.string.info_audio, it) }
            },
            getString(R.string.info_buffer, ((player.bufferedPosition - player.currentPosition) / 1000).coerceAtLeast(0)),
            (resolved ?: current)?.url?.substringBefore('?')?.substringAfterLast('.')?.takeIf { it.length in 2..4 }?.uppercase()?.let { getString(R.string.info_format, it) },
            lastErrorCode?.let { getString(R.string.player_info_error, it) },
        )
        sheet.message(getString(R.string.stream_info), lines.joinToString("\n"))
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
        // The paired TVs play it themselves, in Lumora: first, and also on a phone without Google's cast.
        val paired = app.sync.peers.all().filter { it.tv }
        if (cast == null) {
            if (paired.isEmpty()) showBanner(getString(R.string.cast_unavailable))
            else sheet.list(getString(R.string.cast), paired.map { it.name }) { i -> playOn(paired[i]) }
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
                        updateCastButton()
                        showBanner(getString(R.string.cast_disconnected))
                    }
                }
            }
            return
        }
        val routes = castRoutes(cast)
        val items = if (routes.isEmpty()) listOf(getString(R.string.cast_searching)) else routes.map { it.name }
        sheet.list(getString(R.string.cast), paired.map { it.name } + items + getString(R.string.cast_smart_view)) { at ->
            val i = at - paired.size
            when {
                i < 0 -> playOn(paired[at])
                i == items.size -> openSmartView()
                routes.isEmpty() -> {
                    // Look harder for a moment, then show what turned up.
                    scanForTvs(active = true)
                    showBanner(getString(R.string.cast_looking))
                    handler.postDelayed({ scanForTvs(active = false); if (!isFinishing) showCastPanel() }, 3500)
                }
                else -> if (castChecksOk()) {
                    listenForCastSession(cast)
                    mediaRouter.selectRoute(routes[i])
                }
            }
        }
    }

    /** "Play on that device" (data/sync): Lumora on the paired TV goes on with this, from the same source at the same place. */
    private fun playOn(tv: com.fahadali.lumora.data.sync.SyncPeer) {
        val ch = current ?: return
        val live = ch.kind == Kind.LIVE
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        val at = if (live) 0L else filmPosition()
        val of = if (live) 0L else player.duration.coerceAtLeast(0)
        // A file of this phone is of no use there: the TV finds a source of its own then.
        val stream = pickedStreams[ch.url]?.takeIf { !isLocal(it) }
        showBanner(getString(R.string.cast_looking))
        lifecycleScope.launch {
            val ok = app.sync.send(tv.id, com.fahadali.lumora.data.sync.SyncHub.Title(
                owner(ch), ch.url, ch.kind, item?.title ?: ch.name, item?.subtitle, item?.poster ?: ch.logo, at, of, stream,
            ))
            if (isFinishing || isDestroyed) return@launch
            if (ok && current?.url == ch.url) player.pause()
            showBanner(getString(if (ok) R.string.devices_plays_on else R.string.devices_plays_not, tv.name), long = !ok)
        }
    }

    /** Can this source play on a TV? Says why not; warns about audio TVs can't decode. */
    private fun castChecksOk(): Boolean {
        val ch = resolved ?: current ?: return false
        val needsHeaders = !ch.userAgent.isNullOrBlank() || !ch.referrer.isNullOrBlank() || !ch.headers.isNullOrBlank()
        if (!com.fahadali.lumora.player.cast.Casting.canCast(ch.url, needsHeaders)) {
            showBanner(getString(R.string.cast_source_unsupported), long = true)
            return false
        }
        pickedStreams[current?.url]?.let { st ->
            val risk = com.fahadali.lumora.player.cast.Casting.audioRisk(listOfNotNull(st.name, st.title, st.filename).joinToString(" "))
            if (risk != null) showBanner(getString(R.string.cast_audio_warning, risk), long = true)
        }
        return true
    }

    private fun listenForCastSession(cast: com.google.android.gms.cast.framework.CastContext) {
        castListener?.let { cast.sessionManager.removeSessionManagerListener(it, com.google.android.gms.cast.framework.CastSession::class.java) }
        val listener = object : com.google.android.gms.cast.framework.SessionManagerListener<com.google.android.gms.cast.framework.CastSession> {
            override fun onSessionStarted(s: com.google.android.gms.cast.framework.CastSession, id: String) { startCasting(s); updateCastButton() }
            override fun onSessionResumed(s: com.google.android.gms.cast.framework.CastSession, wasSuspended: Boolean) = updateCastButton()
            override fun onSessionStartFailed(s: com.google.android.gms.cast.framework.CastSession, error: Int) {
                showBanner(getString(R.string.cast_failed))
            }
            override fun onSessionEnded(s: com.google.android.gms.cast.framework.CastSession, error: Int) = updateCastButton()
            override fun onSessionStarting(s: com.google.android.gms.cast.framework.CastSession) = Unit
            override fun onSessionEnding(s: com.google.android.gms.cast.framework.CastSession) = Unit
            override fun onSessionResuming(s: com.google.android.gms.cast.framework.CastSession, id: String) = Unit
            override fun onSessionResumeFailed(s: com.google.android.gms.cast.framework.CastSession, error: Int) = Unit
            override fun onSessionSuspended(s: com.google.android.gms.cast.framework.CastSession, reason: Int) = Unit
        }
        castListener = listener
        cast.sessionManager.addSessionManagerListener(listener, com.google.android.gms.cast.framework.CastSession::class.java)
    }

    /** The Cast glyph takes the scheme's primary while a TV is connected. */
    private fun updateCastButton() {
        val connected = com.fahadali.lumora.player.cast.Casting.context(this)?.sessionManager?.currentCastSession?.isConnected == true
        controlsUi.castConnected = connected
    }

    /**
     * Playing on the phone while the TV is casting: one at a time, so the TV session ends. The
     * phone picks up where the TV got to (it played on while the phone waited at the old place).
     */
    private fun stopCastingForLocalPlay() {
        val manager = com.fahadali.lumora.player.cast.Casting.context(this)?.sessionManager ?: return
        val session = manager.currentCastSession?.takeIf { it.isConnected } ?: return
        if (!isLive()) com.fahadali.lumora.player.cast.CastSessionTracker.positionOn(session, current?.url)?.let(player::seekTo)
        manager.endCurrentSession(true)
        showBanner(getString(R.string.cast_stopped))
    }

    private fun startCasting(session: com.google.android.gms.cast.framework.CastSession) {
        val ch = resolved ?: current ?: return
        val subs = castableSubtitles()
        val ok = com.fahadali.lumora.player.cast.Casting.load(
            session, ch.url, current?.name ?: ch.name, castSubtitle(), current?.logo ?: ch.logo,
            live = isLive(), positionMs = player.currentPosition.coerceAtLeast(0),
            subtitlesUrl = subs?.uri?.toString(), subtitlesLanguage = subs?.language,
        )
        if (!ok) {
            showBanner(getString(R.string.cast_failed))
            return
        }
        // Subtitles on here that the TV can't be given (not a WebVTT file it can fetch): say so.
        if (subs == null && selectedText() != null) showBanner(getString(R.string.cast_subs_phone), long = true)
        // The TV's place becomes the resume point from now on, even after this screen closes.
        current?.takeIf { !isLive() }?.let { item ->
            com.fahadali.lumora.player.cast.CastSessionTracker.track(
                this, session,
                com.fahadali.lumora.player.cast.CastSessionTracker.Item(owner(item), item.url, ch.url, progressMeta(item, 0, 0)),
            )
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
        showBanner(getString(R.string.cast_unavailable))
    }

    /**
     * What Open in hands over: the stream really in the player (a Stremio title's resolved link, not
     * its key), or null while it isn't in yet or another app couldn't play it (a torrent: its link is
     * Lumora's own server on the phone, which stops when Lumora goes to the background; a file of
     * Lumora's; DRM). R3-06, P64.
     */
    private fun externalTarget(): ChannelEntity? {
        val ch = current ?: return null
        val playing = resolved?.takeIf { sourceSetFor == ch.url }
        val target = if (isStremio) playing ?: return null else playing ?: ch
        val torrent = pickedStreams[ch.url]?.torrent == true
        return target.takeIf { PlayerRules.opensExternally(it.url, torrent, drm = !it.drmType.isNullOrBlank()) }
    }

    /**
     * Hand the stream to MX Player / Just Player / VLC, with the stream's own headers (user agent,
     * referrer and the rest: a Stremio source that needs them, an M3U entry's), else the playlist's
     * user agent, as MX's "headers" extra, and the title as the top bar says it.
     */
    private fun openExternally() {
        val ch = current ?: return
        val target = externalTarget() ?: return
        player.pause()
        val title = if (headingIsEpisode) getString(R.string.r3p_pill_join, controlsUi.title, controlsUi.subtitle) else ch.name
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(android.net.Uri.parse(target.url), "video/*")
            .putExtra("title", title)
            .putExtra(Intent.EXTRA_TITLE, title)
        val headers = PlayerRules.externalHeaders(target.userAgent, target.referrer, target.headers, playlistUserAgent)
        if (headers.isNotEmpty()) intent.putExtra("headers", headers)
        // A download on the phone kept through the system's file picker: the other app may read it.
        if (target.url.startsWith("content:")) intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.open_in)))
        } catch (e: android.content.ActivityNotFoundException) {
            showBanner(getString(R.string.no_external_player))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        load(intent)
    }

    private fun load(intent: Intent) {
        saveProgress()
        endStillWatching()
        nextAiring = null
        nextAiringFor = null
        val samePlaylist = playlistId == intent.getLongExtra(EXTRA_PLAYLIST_ID, -1)
        playlistId = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1)
        // A new intent is a fresh start: a resumed title may say so again (P62).
        resumeOfferedFor = null
        endResumeOffer()
        if (::drawer.isInitialized && !samePlaylist) drawer.reset()
        lifecycleScope.launch {
            val playlist = repo.getPlaylist(playlistId)
            playlistUserAgent = playlist?.userAgent
            xtream = playlist?.let { repo.xtreamClient(it) }
            if (!samePlaylist) xtreamInfo.clear()

            val queueUrls = intent.getStringArrayExtra(EXTRA_QUEUE_URLS)
            val linkUrls = intent.getStringArrayExtra(EXTRA_LINK_URLS)
            if (linkUrls != null) {
                // Pasted links: play like live channels (zap, channel list), each with its own
                // headers / DRM. Not tied to a playlist, so nothing is saved for them.
                queueMode = false
                queueItems = emptyList()
                zapKey = null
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
                zapKey = null
                shuffled = intent.getBooleanExtra(EXTRA_SHUFFLED, false)
                val titles = intent.getStringArrayExtra(EXTRA_QUEUE_TITLES).orEmpty()
                val subtitles = intent.getStringArrayExtra(EXTRA_QUEUE_SUBTITLES).orEmpty()
                val posters = intent.getStringArrayExtra(EXTRA_QUEUE_POSTERS).orEmpty()
                val details = intent.getLongArrayExtra(EXTRA_QUEUE_DETAILS)
                if (intent.getBooleanExtra(EXTRA_FRESH, false)) freshUrl = queueUrls.getOrNull(intent.getIntExtra(EXTRA_START_INDEX, 0))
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
                // IPTV films and episodes with a page of their own start on the loading cover (P63):
                // what kind of page it is, known before the first start (one row per show).
                if (xtream != null) lookUpPageKinds(queueItems)
                // A single episode (e.g. resumed from Continue watching): fetch its season in the
                // background so next / previous and autoplay work like they do from the series page.
                if (queueItems.size == 1) queueItems[0].detailsChannelId?.let { expandSeason(it, queueItems[0]) }
            } else if (intent.getLongArrayExtra(EXTRA_CHANNEL_IDS) != null) {
                // An event's feeds (Events now): its channels as the list, so zapping and the
                // failover move between them.
                queueMode = false
                queueItems = emptyList()
                zapKey = null
                val channelId = intent.getLongExtra(EXTRA_CHANNEL_ID, -1)
                channels = repo.channelsByIds(intent.getLongArrayExtra(EXTRA_CHANNEL_IDS)!!.toList())
                index = channels.indexOfFirst { it.id == channelId }.coerceAtLeast(0)
            } else {
                queueMode = false
                queueItems = emptyList()
                val channelId = intent.getLongExtra(EXTRA_CHANNEL_ID, -1)
                val kind = intent.getStringExtra(EXTRA_KIND) ?: Kind.LIVE
                val group = intent.getStringExtra(EXTRA_GROUP)
                val favorites = intent.getBooleanExtra(EXTRA_FAVORITES, false)
                channels = repo.channelsForZapping(playlistId, kind, group, favorites)
                index = channels.indexOfFirst { it.id == channelId }.coerceAtLeast(0)
                // A playlist's live list: the channel list can switch to its other groups (P66).
                zapKey = if (kind == Kind.LIVE && playlistId >= 0) ChannelDrawer.ListKey(group?.takeIf { !favorites }, favorites) else null
            }
            if (channels.isEmpty()) {
                finish()
                return@launch
            }
            controlsUi.favoriteShown = !queueMode && playlistId >= 0
            updateQueueButtons()
            play()
        }
    }

    // ── Playback ────────────────────────────────────────────────────────────────

    private fun play(forceHls: Boolean = false) {
        val channel = current ?: return
        if (!forceHls) {
            retries = 0
            triedHlsFallback = false
        }
        setErrorShown(false)
        // Another channel's sound belonged to the picture before.
        if (otherSoundFor != channel.url) otherSound.stop()
        overlays.audio = null
        // The Up next card and its countdown belong to the item before; so does "Still watching?".
        cancelUpNextCountdown()
        upNextCard?.hide(animate = false)
        // Post-play (R2-08) belongs to the item before too, and so does its wait at the end.
        endPostPlay()
        // "Choose source" was for another episode (zapped away before it came up): not this one.
        if (chooseSourceFor != channel.url) chooseSourceFor = null
        endStillWatching()
        // Catch-up kit: the last item's lines, captions and recap go (a retry keeps its recap).
        transcript.reset(channel.url)
        if (secondFor != channel.url) loadSecond(channel)
        stopCatchUp()
        // "What was that?" belongs to the item before: its subtitles go back as they were.
        endWhatWasThat()
        // Lumora: this title's colours (the same show's next episode keeps them, no fade).
        followTitlePalette(channel)
        if (!forceHls) {
            endRecap(play = false)
            dozeHoldFor = null
            // Bedtime: a kids' profile's episodes a night.
            nightHoldFor = null
            hideTonightCard()
            if (nightLimitReached(channel)) showTonightCard(channel)
        }
        // Until the first frame: spinner + the channel / title name, so a slow stream never looks dead.
        // Stremio films / episodes, and IPTV ones with a page (R3-06, P63), get the loading cover
        // instead (backdrop, filling logo or the title, status).
        firstFrameShown = false
        // The badges are the new stream's, never the old one's (P61); "Start over" belongs to its item (P62).
        clearStreamBadges()
        if (resumeOffer?.url != channel.url) endResumeOffer()
        if (wantsCover(channel)) showLoadingCover(channel) else hideLoadingCover(fade = false)
        setSpinner(true)
        // An episode says "S1 E3 · Pilot", not its queue name "3. Pilot" (P61).
        // (Not over the picture: the opening screen shows the title with Back until the first frame.)
        if (coverFor == null && isInPip()) showBanner(episodeLine(channel) ?: channel.name)
        showHeading(channel)
        if (!queueMode) updateFavoriteButton()
        epgJob?.cancel()
        fromStart = null
        controlsUi.programme = null
        if (channel.kind == Kind.LIVE) loadBackup(channel)
        // Live channels are levelled (Even sound), each by its own loudness.
        sound.play(channel.url, channel.kind == Kind.LIVE)
        // Its reminder's countdown / "On now" has done its job.
        if (channel.kind == Kind.LIVE && channel.id > 0) com.fahadali.lumora.work.Reminders.playing(this, channel.id)
        if (channel.kind == Kind.LIVE) {
            loadNowNext(channel)
            if (channel.playlistId >= 0) lifecycleScope.launch { repo.markWatched(channel.playlistId, channel.url) }
        }
        // The guide is an action in the row now (guideWanted): the same condition as its old button.
        updateQueueButtons()
        if (!forceHls) lookUpNextAiring(channel)
        if (tabletop) refreshDeck(force = true)

        // One start at a time. `current` on its own wasn't enough: picking another source for the
        // SAME title left the older resolve running, and whichever answered last won.
        playJob?.cancel()
        val token = ++playToken
        // The addons' subtitles are asked for together with the source, so the right one goes in
        // with the stream (attached after READY, it rebuffered the picture).
        if (wantsAutoSubs(channel)) startAddonSubs(channel)
        // Catch-up kit: what's said in it (the addons' subtitles, also while subtitles are off).
        if (channel.kind != Kind.LIVE && (settings.missedThat || settings.resumeRecap)) loadTranscript(channel)
        playJob = lifecycleScope.launch {
            // Resume movies / episodes where they were left: a little earlier after a break
            // (SmartResume), and after a few days away a recap first.
            val pending = pendingSeekMs?.also { pendingSeekMs = null }
            // Only the initial, explicitly resumed item overrides the autoplay preference.
            val explicitResume = intent.getBooleanExtra(EXTRA_RESUME, false)
            intent.removeExtra(EXTRA_RESUME)
            val stored = if (pending == null && channel.kind != Kind.LIVE && (explicitResume || settings.resumePlayback)) repo.progressFor(owner(channel), channel.url) else null
            val away = stored?.let { System.currentTimeMillis() - it.updatedAt } ?: 0L
            val resumeAt = pending ?: stored?.positionMs?.let { if (settings.smartResume) SmartResume.adjust(it, away) else it }
            // How long the title ran last time: a "source" far shorter than that is an error clip.
            if (pending == null) expectedRun = stored?.durationMs?.takeIf { it > 0 }?.let { channel.url to it }
            else if (expectedRun?.first != channel.url) expectedRun = null
            if (token != playToken) return@launch // user zapped or re-picked meanwhile
            val doze = if (pending == null && !forceHls) takeDoze(channel.url) else null
            if (doze != null) offerDoze(channel, doze, resumeAt)
            // Long-press › Choose source: the Sources panel comes first, not a recap under it.
            else if (pending == null && !forceHls && settings.resumeRecap && chooseSourceFor != channel.url) maybeRecap(channel, stored, away, resumeAt, token)
            if (token != playToken) return@launch
            // Resumed by itself, with nothing saying so: "Resumed at 42:10 · Start over" once it's on (P62).
            val firstStart = resumeOfferedFor != channel.url
            resumeOfferedFor = channel.url
            if (firstStart) {
                val offered = PlayerRules.offersStartOver(
                    PlayerRules.ResumeStart(
                        firstStart = true,
                        handedStart = pending != null || forceHls,
                        stored = stored != null,
                        resumeAtMs = resumeAt,
                        carded = holdsStart(channel.url) || overlays.tonight != null,
                        chosen = chooseSourceFor == channel.url,
                    )
                )
                resumeOffer = if (offered && resumeAt != null) ResumeOffer(channel.url, resumeAt) else null
            }
            val target = if (channel.url.startsWith("stremio:")) resolveStremio(channel, token) ?: return@launch
            else {
                // A live channel or a plain link: whatever was being torrented is not wanted now.
                app.torrentsIfStarted?.stop()
                // A downloaded IPTV film / episode (W6-POLISH, 10e): its file plays, while the
                // title's url (and this queue's profile) stays its resume point, tick and
                // Continue watching key. Anything else plays its own url, as before.
                val plays = QueuePlay.target(queueMode, channel.url, owner(channel), pickedStreams[channel.url]).plays
                if (plays == channel.url) channel else channel.copy(url = plays)
            }
            if (token != playToken) return@launch
            resolved = target
            // The scrub bubble's frames: a file's, or a Stremio title's own link (never an IPTV account's: it may allow one connection).
            scrubFrames(target, link = Stremio.parseKey(channel.url) != null)
            findChapters(target, link = Stremio.parseKey(channel.url) != null)
            val side = sideSubtitles(channel, target)
            if (token != playToken) return@launch
            val source = sources.create(target, playlistUserAgent, forceHls, side, ownLook, liveHold.takeIf { !queueMode && channel.kind == Kind.LIVE })
            // Only once the player is actually on screen (PiP counts as started). Resolving a source
            // can take a minute; finishing it after the user had left started the sound with nothing
            // to see. The resolve itself keeps running, so coming back is instant.
            lifecycle.withStarted {
                if (token != playToken) return@withStarted
                updateMediaMetadata(channel)
                // "Replay the last 2 min" picked on the recap before the stream was here.
                val start = replayFrom?.also { replayFrom = null } ?: resumeAt
                startedAtMs = start
                if (start != null) player.setMediaSource(source, start) else player.setMediaSource(source)
                sourceSetFor = channel.url
                wasReady = false
                watchForStall()
                // From here the formats in the player are this stream's (P61).
                badgesLive = true
                player.prepare()
                // A recap, the doze choice or the nightly limit holds the start: it plays when they go.
                player.playWhenReady = !holdsStart(channel.url)
                if (coverFor == channel.url) followCoverBuffering()
            }
        }
    }

    /** The top bar shows a show's name over "S1 E6 · Exit Wounds" (see [showHeading]). */
    private var headingIsEpisode = false

    /**
     * The top bar's two lines (Lumora Cinematic, D-07): an episode of a show in the queue reads as
     * the show's name (PLAYER_TITLE) over "S1 E6 · Exit Wounds"; anything else as before, its name
     * over its group (a live channel's "Now · Next" replaces that line when it's in, loadNowNext).
     */
    private fun showHeading(ch: ChannelEntity) {
        val heading = episodeHeading(ch)
        if (heading == null) {
            headingIsEpisode = false
            controlsUi.title = ch.name
            controlsUi.subtitle = ch.groupTitle.orEmpty()
            return
        }
        headingIsEpisode = true
        controlsUi.title = com.fahadali.lumora.ui.common.Titles.clean(heading.show)
        controlsUi.subtitle = episodeLineOf(heading)
    }

    /**
     * [ch] as an episode of a show in the queue (at [at]): a Stremio series key, an Xtream episode,
     * or an item of a series page (a downloaded episode plays from a file). Null: not an episode.
     */
    private fun episodeHeading(ch: ChannelEntity, at: Int = index): PlayerRules.EpisodeHeading? {
        val item = queueItems.getOrNull(at)?.takeIf { queueMode && it.url == ch.url } ?: return null
        val episode = isEpisode(ch) || item.detailsChannelId?.let { pageKinds[it] } == Kind.SERIES
        return PlayerRules.episodeHeading(ch.url, episode, item.title, item.subtitle, ch.name)
    }

    /** "S1 E3 · Pilot" (R3-06, P61): the top bar's line, the zap banner's and the loading cover's. */
    private fun episodeLineOf(h: PlayerRules.EpisodeHeading): String =
        getString(R.string.cine_player_episode_line, episodeLabel(h.season, h.episode), h.title)

    /** [ch]'s "S1 E3 · Pilot", or null when it isn't an episode of a show. */
    private fun episodeLine(ch: ChannelEntity?, at: Int = index): String? =
        ch?.let { episodeHeading(it, at) }?.let(::episodeLineOf)

    /** What the zap banner says: an episode's line, a film's name, a channel's number and name. */
    private fun zapBanner(): String {
        val ch = current ?: return ""
        return if (queueMode) episodeLine(ch) ?: ch.name else "${index + 1}  ${ch.name}"
    }

    /** What a TV shows under the title when casting: the line the top bar had before D-07. */
    private fun castSubtitle(): String? =
        if (headingIsEpisode) current?.groupTitle else controlsUi.subtitle.ifEmpty { null }

    // ── Tabletop deck (W10-A): half-folded on a table, the picture up top, a deck below ──

    private var deckRef: TabletopDeck? = null
    /** Made the first time the phone is half-folded: in the title's colours, with its scrubber and "What was that?". */
    private val deck: TabletopDeck
        get() = deckRef ?: TabletopDeck(findViewById(android.R.id.content)).also { d ->
            deckRef = d
            d.setPalette(art)
            d.onScrub = { ms -> deckScrub(ms) }
            d.onWhatWasThat = { whatWasThat() }
            d.setCatchingUp(wwt.active)
        }
    /** The deck is below the hinge: the full-screen cards (tonight's limit) carry on across it. */
    private val deckSlot = com.fahadali.lumora.player.overlays.PlayerDeckSlot()
    private var deckCoverRef: androidx.compose.ui.platform.ComposeView? = null

    /**
     * Over the deck (made with it, in the same content frame, above it): the deck's half of the
     * cards that take the whole screen ([com.fahadali.lumora.player.overlays.PlayerDeckOverlay]).
     * It composes nothing and takes no touch while no such card is up, so the deck works through it.
     */
    private fun syncDeckCover(top: Int, height: Int, shown: Boolean) {
        val host = findViewById<android.widget.FrameLayout>(android.R.id.content)
        val v = deckCoverRef ?: if (!shown) return else androidx.compose.ui.platform.ComposeView(this).also { cv ->
            cv.setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            cv.setContent {
                // As the controls: Lumora's warm light where no title colour is on show.
                com.fahadali.lumora.ui.m3e.LumoraTheme(dark = true) { com.fahadali.lumora.ui.m3e.LumoraLightTheme {
                    com.fahadali.lumora.player.overlays.PlayerDeckOverlay(overlays, overlaysListener)
                } }
            }
            host.addView(cv, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, android.view.Gravity.TOP))
            deckCoverRef = cv
        }
        if (shown) {
            val lp = v.layoutParams as android.widget.FrameLayout.LayoutParams
            if (lp.topMargin != top || lp.height != height) {
                lp.topMargin = top
                lp.height = height
                v.layoutParams = lp
            }
            // Above the deck (made after it, but keep it so if the deck was remade).
            v.bringToFront()
        }
        v.isVisible = shown
        deckSlot.below = shown
    }

    /** The hinge while the phone is half-folded with it across (tabletop); null otherwise. */
    private var tabletopFold: android.graphics.Rect? = null
    private var tabletop = false
    private var tabletopAnim: android.animation.ValueAnimator? = null
    private var deckKey: String? = null

    /** Follows the fold: half-folded with the hinge across is tabletop; flat or folded, as always. */
    private fun watchPosture() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                androidx.window.layout.WindowInfoTracker.getOrCreate(this@PlayerActivity)
                    .windowLayoutInfo(this@PlayerActivity)
                    .collect { info ->
                        val fold = info.displayFeatures.filterIsInstance<androidx.window.layout.FoldingFeature>().firstOrNull()
                        tabletopFold = fold?.takeIf {
                            it.state == androidx.window.layout.FoldingFeature.State.HALF_OPENED &&
                                it.orientation == androidx.window.layout.FoldingFeature.Orientation.HORIZONTAL
                        }?.bounds
                        applyTabletop()
                    }
            }
        }
    }

    private fun applyTabletop() {
        if (tabletopFold == null || isInPip()) {
            if (tabletop) leaveTabletop()
            return
        }
        val root = binding.root
        root.doOnLayout {
            val fold = tabletopFold?.takeIf { !isInPip() } ?: return@doOnLayout
            val at = IntArray(2)
            root.getLocationInWindow(at)
            val top = fold.top - at[1]
            val bottom = fold.bottom - at[1]
            // A hinge that doesn't split this window in two (split screen, say): as always.
            if (top < root.height / 4 || bottom > root.height * 3 / 4) {
                if (tabletop) leaveTabletop()
                return@doOnLayout
            }
            tabletop = true
            // Everything over the picture (controls, cover, panels, gestures) follows the padding.
            animateSplit(root.height - top)
            deck.show(root.top + bottom, root.height - bottom)
            syncDeckCover(root.top + bottom, root.height - bottom, shown = true)
            refreshDeck(force = true)
            handler.removeCallbacks(deckTick)
            handler.post(deckTick)
        }
    }

    private fun leaveTabletop() {
        tabletop = false
        handler.removeCallbacks(deckTick)
        animateSplit(0)
        deck.hide()
        syncDeckCover(0, 0, shown = false)
        drawer.dock(null)
        deckKey = null
        controlsUi.tabletop = false
    }

    /** The picture into the top of the screen, [pad] above the bottom (0: the whole screen), smoothly. */
    private fun animateSplit(pad: Int) {
        val root = binding.root
        tabletopAnim?.cancel()
        if (root.paddingBottom == pad) return
        tabletopAnim = android.animation.ValueAnimator.ofInt(root.paddingBottom, pad).apply {
            duration = 320
            interpolator = com.fahadali.lumora.ui.common.Motion.DECELERATE
            addUpdateListener { root.updatePadding(bottom = it.animatedValue as Int) }
            start()
        }
    }

    private val deckTick = object : Runnable {
        override fun run() {
            if (!tabletop) return
            refreshDeck(force = false)
            // The scrubber follows the player twice a second (F.7).
            handler.postDelayed(this, DECK_TICK_MS)
        }
    }

    /** The deck for what's playing: live with a list, the channels; else transport, actions, episodes, lines. */
    private fun refreshDeck(force: Boolean) {
        if (!tabletop) return
        val live = isLive()
        val liveList = live && !queueMode && channelListWanted()
        // The deck holds the transport, the seek bar and the actions (not with the channel list:
        // then the picture's half keeps the controls): the controls show their top bar only.
        controlsUi.tabletop = !liveList
        val key = "$liveList|$live|$queueMode|${channels.size}|$index|$isStremio|${System.identityHashCode(channels)}|${actionsKeyNow()}"
        if (force || key != deckKey) {
            deckKey = key
            if (liveList) {
                deck.live()
                // The list's header (its group, its search) comes along and keeps what it holds.
                drawer.dock(deck.listSlot)
                drawer.setList(channels, index, zapKey)
            } else {
                drawer.dock(null)
                deck.vod(
                    seekLabel = if (live) null else "${settings.seekStepMs / 1000} s",
                    onSeek = { forward -> deckSeek(forward) },
                    onPlayPause = { togglePlayPause() },
                    actions = deckActions(live),
                    episodeNames = if (queueMode) channels.map { it.name } else emptyList(),
                    current = index,
                    onEpisode = { i -> if (i != index) jumpTo(i) },
                    stepMs = settings.seekStepMs.toLong(),
                )
            }
        }
        deck.setPlaying(player.playWhenReady)
        if (!liveList && !live) {
            // Nothing known about the length yet (the cover's up, still loading): it waits, disabled.
            deck.setProgress(player.currentPosition, if (hasTimeline()) player.duration else 0L, player.bufferedPosition)
        }
        if (!liveList) {
            val pos = player.currentPosition
            deck.lines(transcript.last(3, pos).filter { pos - it.startMs < SAID_WINDOW_MS }) { l ->
                // Back to that line, with its words when subtitles are off.
                startCatchUp(player.currentPosition)
                player.seekTo((l.startMs - 1_500).coerceAtLeast(0))
            }
        }
    }

    /**
     * The deck's actions: the controls' own row (the same actions, in the same order, saying the same
     * state: "Subtitles · EN"), then More for the rest (Sleep timer, Boost, Stream info, the picture's
     * shape…). Episodes are left out when the deck's own episode row is there.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun deckActions(live: Boolean): List<TabletopDeck.Action> = buildList {
        val all = playerActions()
        val split = PlayerActions.split(all.map { it.id }, resources.configuration.screenWidthDp)
        val episodesRow = queueMode && channels.size > 1
        for (id in split.row) {
            if (id == ActionId.EPISODES && episodesRow) continue
            val a = all.firstOrNull { it.id == id } ?: continue
            val label = a.state?.let { getString(R.string.cine_player_label_state, a.name, it) } ?: a.name
            add(TabletopDeck.Action(a.icon, label, a.hold, a.run))
        }
        if (split.more.isNotEmpty()) add(TabletopDeck.Action(LumoraIcons.more, getString(R.string.cine_player_more)) { showMore() })
    }

    /** The deck's back / forward: the same seek as everywhere ([seekStep]), its ripple over the picture. */
    private fun deckSeek(forward: Boolean) = seekFromSide(forward)

    /** The deck's scrubber let go (or one of its key presses) at [ms]. */
    private fun deckScrub(ms: Long) {
        if (!hasTimeline()) return
        player.seekTo(ms.coerceIn(0L, player.duration))
        refreshDeck(force = false)
    }

    // ── "What was that?" (Lumora, AB F.7): back 10 s with the subtitles on, then as they were ──

    private val wwt = WhatWasThat()
    /** The subtitle choice before a tap forced them on, and what it forced (to tell the user's own change from ours). */
    private var wwtBefore: SubsState? = null
    private var wwtForced: SubsState? = null

    /** The text part of the track selection: subtitles off or on, and the track picked. */
    private data class SubsState(val disabled: Boolean, val overrides: List<TrackSelectionOverride>)

    private fun subsState(): SubsState {
        val p = player.trackSelectionParameters
        return SubsState(
            p.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT),
            p.overrides.values.filter { it.type == C.TRACK_TYPE_TEXT },
        )
    }

    private val wwtTick = object : Runnable {
        override fun run() {
            if (!wwt.active) return
            onWhatWasThatAction(wwt.onPosition(player.currentPosition))
            if (wwt.active) handler.postDelayed(this, WWT_TICK_MS)
        }
    }

    /**
     * The deck's button: back 10 s from here with the subtitles on (the track picked before, else
     * the profile's subtitle language, else the first), until 2 s past here. Again while it catches
     * up: another 10 s back. No subtitle track at all: it only goes back, and says so (or, with a
     * transcript, "Missed that?" shows the words, as a step back does).
     */
    private fun whatWasThat() {
        if (isLive() || !hasTimeline()) return
        val pos = player.currentPosition
        val subsOn = selectedText() != null
        val available = textTracksAvailable()
        val start = wwt.start(pos, subsOn, android.os.SystemClock.uptimeMillis(), available)
        if (start.forceSubs) {
            wwtBefore = subsState()
            forceSubtitlesOn()
            wwtForced = subsState()
        }
        if (start.noSubtitles) {
            // The transcript's words when there is one (Settings › "Missed that?"), else a word.
            if (settings.missedThat && transcript.hasFile) startCatchUp(pos) else showBanner(getString(R.string.lumora_no_subtitles))
        }
        player.seekTo(start.seekToMs)
        // Paused: it plays the moment again, unless something holds the start (the recap, the
        // doze question, tonight's limit: those end themselves).
        val url = current?.url
        if (!player.playWhenReady && url != null && !holdsStart(url) && stillWatchingFor == null) player.play()
        deckRef?.setCatchingUp(wwt.active)
        handler.removeCallbacks(wwtTick)
        if (wwt.active) handler.postDelayed(wwtTick, WWT_TICK_MS)
        refreshDeck(force = false)
    }

    /** A subtitle track this video can show. */
    private fun textTracksAvailable(): Boolean = player.currentTracks.groups.any { g ->
        g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.isTrackSupported(it) }
    }

    /**
     * Subtitles on for the catch-up: the track picked before (turned off since) when it's in this
     * video, else one in the profile's subtitle language, else the first. Nothing is remembered for
     * the next episode (sessionSubs / sessionText stay as they are).
     */
    private fun forceSubtitlesOn() {
        val params = player.trackSelectionParameters
        val text = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val b = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        val picked = params.overrides.values.any { o -> o.type == C.TRACK_TYPE_TEXT && text.any { it.mediaTrackGroup == o.mediaTrackGroup } }
        if (!picked) {
            val want = textLanguage()
            fun find(test: (Tracks.Group, Int) -> Boolean) =
                text.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { i -> g.isTrackSupported(i) && test(g, i) }?.let { g to it } }
            val choice = find { g, i -> com.fahadali.lumora.data.Lang.same(g.getTrackFormat(i).language, want) } ?: find { _, _ -> true }
            if (choice != null) b.setOverrideForType(TrackSelectionOverride(choice.first.mediaTrackGroup, choice.second))
        }
        player.trackSelectionParameters = b.build()
    }

    private fun onWhatWasThatAction(action: WhatWasThat.Action) {
        if (action == WhatWasThat.Action.RESTORE_SUBS) restoreSubtitles()
        if (!wwt.active) {
            handler.removeCallbacks(wwtTick)
            wwtBefore = null
            wwtForced = null
        }
        deckRef?.setCatchingUp(wwt.active)
    }

    /**
     * The subtitles as they were before the tap, unless the user changed them meanwhile (then
     * their choice stays). Only the text part changes: audio or quality picked meanwhile stays.
     */
    private fun restoreSubtitles() {
        val before = wwtBefore ?: return
        val forced = wwtForced
        wwtBefore = null
        wwtForced = null
        if (forced != null && subsState() != forced) return
        val b = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, before.disabled)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        before.overrides.forEach { b.addOverride(it) }
        player.trackSelectionParameters = b.build()
    }

    /** Another item, or the player going: the catch-up ends and the subtitles are given back. */
    private fun endWhatWasThat() {
        onWhatWasThatAction(wwt.cancel())
    }

    // ── Catch-up kit (W9-A): the recap, "Missed that?", the pause card ──

    private val transcript = com.fahadali.lumora.data.Transcript()
    private var transcriptJob: Job? = null
    /** The recap on screen holds the start of this item (its url). */
    private var recapFor: String? = null
    private var recapShownAt = 0L
    private var recapReadMs = 0L
    private var recapResumeAt: Long? = null
    /** Where the recap's last lines are taken from (the stop point), when it shows them. */
    private var recapLinesAt: Long? = null
    private var recapJob: Job? = null
    private val endRecapNow = Runnable { endRecap(play = true) }
    /** "Replay the last 2 min" picked before the stream was in the player: where it starts. */
    private var replayFrom: Long? = null
    /** The item whose stream is in the player. */
    private var sourceSetFor: String? = null

    /**
     * Back after a few days: what this is and where it was, before it plays. Resuming: "You
     * stopped 9 days ago at 1:12:40", this one's synopsis and the last lines said; a new episode
     * after a long break: the one before it ("Previously").
     */
    private suspend fun maybeRecap(ch: ChannelEntity, stored: WatchProgressEntity?, away: Long, resumeAt: Long?, token: Int) {
        if (isInPip()) return
        val now = System.currentTimeMillis()
        val resuming = stored != null && stored.positionMs >= RECAP_MIN_POSITION_MS && away >= SmartResume.RECAP_GAP_MS
        val previous = if (!resuming && (stored == null || stored.positionMs < RECAP_MIN_POSITION_MS) && queueMode) channels.getOrNull(index - 1) else null
        val before = previous?.let { repo.progressFor(owner(it), it.url) }
        if (token != playToken) return
        val previously = previous != null && before != null && now - before.updatedAt >= SmartResume.RECAP_GAP_MS
        if (!resuming && !previously) return
        val at = if (resuming) stored!!.updatedAt else before!!.updatedAt
        val ago = android.text.format.DateUtils.getRelativeTimeSpanString(at, now, android.text.format.DateUtils.DAY_IN_MILLIS).toString()
        val ui = RecapUi(
            whenText = if (resuming) getString(R.string.recap_stopped, ago, formatTime(stored!!.positionMs)) else getString(R.string.recap_last_watched, ago),
            title = if (resuming) ch.name else getString(R.string.recap_previously, previous!!.name),
            // "Replay the last 2 min" only when resuming.
            replay = resuming,
        )
        recapResumeAt = resumeAt
        recapLinesAt = if (resuming) stored!!.positionMs else null
        showRecap(ch.url, ui)
        val about = if (resuming) ch else previous!!
        recapJob?.cancel()
        recapJob = lifecycleScope.launch {
            val text = synopsisOf(about)
            if (recapFor != ch.url || text == null) return@launch
            overlays.recap?.synopsis = text
            restartRecapTimer()
        }
        fillRecapLines()
    }

    /** The recap's answers (a tap anywhere plays; "Replay the last 2 min" goes back first). */
    private fun recapPlay() = endRecap(play = true)

    private fun recapReplay() {
        val url = recapFor ?: return
        val from = ((recapResumeAt ?: 0L) - REPLAY_MS).coerceAtLeast(0)
        if (sourceSetFor == url) player.seekTo(from) else replayFrom = from
        endRecap(play = true)
    }

    private fun showRecap(url: String, ui: RecapUi) {
        recapFor = url
        recapShownAt = android.os.SystemClock.uptimeMillis()
        recapReadMs = SmartResume.readingMs(ui.words())
        // A readable column on a wide screen and fewer lines on a short one: the overlay's (M3E).
        overlays.recap = ui
        // The cover's logo steps back behind it.
        updateCoverContent()
        recapTimerRunning = false
        if (sourceSetFor == url && player.playbackState == Player.STATE_READY) scheduleRecapEnd()
    }

    /** The recap's reading bar runs (the stream is ready; the clock, [endRecapNow], decides). */
    private var recapTimerRunning = false

    /** Ready to play: the recap goes once it's been up long enough to read (its bar shows how long). */
    private fun scheduleRecapEnd() {
        if (recapFor == null || recapTimerRunning) return
        val left = (recapShownAt + recapReadMs - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0)
        handler.removeCallbacks(endRecapNow)
        handler.postDelayed(endRecapNow, left)
        val from = (1f - left.toFloat() / recapReadMs.coerceAtLeast(1)).coerceIn(0f, 1f)
        recapTimerRunning = true
        overlays.recap?.timer = TimerBar(from, left)
    }

    /** More to read came in (the synopsis, the last lines): longer up, from when it showed; the bar restarts. */
    private fun restartRecapTimer() {
        if (recapFor == null) return
        recapReadMs = SmartResume.readingMs(overlays.recap?.words() ?: 0)
        val running = recapTimerRunning
        recapTimerRunning = false
        overlays.recap?.timer = null
        handler.removeCallbacks(endRecapNow)
        if (running) scheduleRecapEnd()
    }

    private fun endRecap(play: Boolean) {
        val url = recapFor ?: return
        recapFor = null
        recapLinesAt = null
        recapJob?.cancel()
        handler.removeCallbacks(endRecapNow)
        recapTimerRunning = false
        overlays.recap = null
        updateCoverContent()
        if (play && current?.url == url) player.playWhenReady = true
    }

    /** The recap's last lines said before the stop point, once the transcript is in. */
    private fun fillRecapLines() {
        val at = recapLinesAt ?: return
        val ui = overlays.recap ?: return
        if (recapFor == null || ui.lines.isNotEmpty()) return
        val short = binding.root.height / resources.displayMetrics.density < SHORT_SCREEN_DP
        val lines = transcript.last(if (short) 2 else 3, at).filter { at - it.endMs < 120_000 }
        if (lines.isEmpty()) return
        ui.lines = lines.map { it.text.replace('\n', ' ') }
        restartRecapTimer()
    }

    /** A title's synopsis: Stremio's episode overview / film description, Xtream's plot. */
    private suspend fun synopsisOf(ch: ChannelEntity): String? = try {
        val key = Stremio.parseKey(ch.url)
        if (key != null) {
            val (type, id) = key
            val meta = coverMeta(type, coverTitleId(id))
            if (type == Stremio.TYPE_SERIES) {
                val parts = id.split(':')
                val season = parts.getOrNull(parts.size - 2)?.toIntOrNull()
                val episode = parts.lastOrNull()?.toIntOrNull()
                meta?.videos?.firstOrNull { it.id == id }?.overview
                    ?: meta?.videos?.firstOrNull { it.season == season && it.episode == episode }?.overview
            } else meta?.preview?.description
        } else xtreamPlot(ch)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }?.trim()?.takeIf { it.isNotEmpty() }

    /** Xtream: the episode's plot from its series' info, a film's from its own. */
    private suspend fun xtreamPlot(ch: ChannelEntity): String? {
        if (xtream == null) return null
        val rowId = queueItems.firstOrNull { it.url == ch.url }?.detailsChannelId ?: return null
        val row = repo.getChannel(rowId) ?: return null
        val sid = row.streamId ?: return null
        return if (row.kind == Kind.SERIES) {
            val episodeId = ch.url.substringAfterLast('/').substringBefore('.').toLongOrNull() ?: return null
            xtreamSeriesInfo(sid)?.episodes?.values?.flatten()?.firstOrNull { it.id == episodeId }?.plot
        } else xtreamVodInfo(sid)?.plot
    }

    /**
     * The Xtream series / film info, one request per title and player (the loading cover's
     * backdrop, the Episodes panel's facts, the recap's synopsis and the season queue share it).
     * Only answers are kept: a failure is asked again next time, never remembered as "none".
     */
    private val xtreamInfo = HashMap<String, kotlinx.coroutines.Deferred<Any?>>()

    private suspend fun xtreamSeriesInfo(seriesId: Long): com.fahadali.lumora.data.xtream.SeriesInfo? =
        xtreamInfoOf("series:$seriesId") { it.seriesInfo(seriesId) } as? com.fahadali.lumora.data.xtream.SeriesInfo

    private suspend fun xtreamVodInfo(vodId: Long): com.fahadali.lumora.data.xtream.VodInfo? =
        xtreamInfoOf("vod:$vodId") { it.vodInfo(vodId) } as? com.fahadali.lumora.data.xtream.VodInfo

    private suspend fun xtreamInfoOf(key: String, fetch: suspend (XtreamClient) -> Any?): Any? {
        val client = xtream ?: return null
        val asked = xtreamInfo[key]?.takeIf { !it.isCancelled } ?: lifecycleScope.async {
            try {
                fetch(client)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }.also { xtreamInfo[key] = it }
        val answer = asked.await()
        if (answer == null && xtreamInfo[key] === asked) xtreamInfo.remove(key)
        return answer
    }

    /**
     * A Stremio film / episode's lines from the addons' subtitles in your subtitle language (also
     * while subtitles are off), kept in the cache: "Missed that?", the pause card, the recap.
     */
    private fun loadTranscript(ch: ChannelEntity) {
        if (transcript.fileFor == ch.url) return
        val (type, _) = Stremio.parseKey(ch.url) ?: return
        if (type == Stremio.TYPE_TV || type == Stremio.TYPE_CHANNEL) return
        transcriptJob?.cancel()
        startAddonSubs(ch)
        val subs = addonSubs?.takeIf { addonSubsFor == ch.url } ?: return
        val want = textLanguage()
        transcriptJob = lifecycleScope.launch {
            val list = try { subs.await() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
            // Which release plays is known once the source is: its own subtitles say the right line at the right time.
            kotlinx.coroutines.withTimeoutOrNull(SOURCE_WAIT_MS) { while (sourceSetFor != ch.url) kotlinx.coroutines.delay(250) }
            if (current?.url != ch.url) return@launch
            val best = fileSubs.ranked(list).firstOrNull { com.fahadali.lumora.data.Lang.same(it.lang, want) } ?: return@launch
            val lines = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { transcriptLines(best.url, best.lang, ch.url) } ?: return@launch
            if (current?.url != ch.url) return@launch
            transcript.setFile(ch.url, lines)
            fillRecapLines()
        }
    }

    // ── A second subtitle language ──

    /** Its layer, made the first time it is wanted. */
    private var secondSubs: SecondSubtitles? = null
    private var secondJob: kotlinx.coroutines.Job? = null
    /** The title its lines are of (or are being fetched for). */
    private var secondFor: String? = null

    /** The language picked in Subtitles, for [ch]: the addons' best file of it, the one made for this release first. [said]: a miss is told. */
    private fun loadSecond(ch: ChannelEntity, said: Boolean = false) {
        secondJob?.cancel()
        secondSubs?.set(null)
        secondFor = ch.url
        val want = settings.secondSubtitles ?: return
        val type = Stremio.parseKey(ch.url)?.first ?: return
        if (type == Stremio.TYPE_TV || type == Stremio.TYPE_CHANNEL) return
        startAddonSubs(ch)
        val subs = addonSubs?.takeIf { addonSubsFor == ch.url } ?: return
        secondJob = lifecycleScope.launch {
            val list = try { subs.await() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
            kotlinx.coroutines.withTimeoutOrNull(SOURCE_WAIT_MS) { while (sourceSetFor != ch.url) kotlinx.coroutines.delay(250) }
            if (current?.url != ch.url) return@launch
            val best = fileSubs.ranked(list).firstOrNull { com.fahadali.lumora.data.Lang.same(it.lang, want) }
            val lines = best?.let { b -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { transcriptLines(b.url, b.lang, ch.url) } }
            if (current?.url != ch.url) return@launch
            if (lines == null) {
                if (said) showBanner(getString(R.string.r2p_subs_none_in_lang, languageName(want)))
                return@launch
            }
            layer().set(lines)
        }
    }

    private fun layer(): SecondSubtitles = secondSubs ?: SecondSubtitles(this, { player.currentPosition }) { com.fahadali.lumora.ui.lumen.Lumen.accent(this) }.also { s ->
        secondSubs = s
        val at = binding.playerView.subtitleView?.let { binding.playerView.indexOfChild(it) } ?: 0
        binding.playerView.addView(s.view, at + 1, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
        subtitles.second = s
        s.over(player.currentCues)
        s.run(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
    }

    /** A subtitle file's lines: from the cache, else fetched, decoded and kept (the last 30). */
    private fun transcriptLines(url: String, lang: String?, key: String?): List<com.fahadali.lumora.data.Transcript.Line>? {
        val dir = java.io.File(cacheDir, "transcripts").apply { mkdirs() }
        val file = java.io.File(dir, "${SubtitleZip.copyName(url, key)}.txt")
        var text = if (file.exists()) runCatching { file.readText() }.getOrNull() else null
        if (text == null) {
            val bytes = runCatching {
                app.http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes()?.let { SubtitleZip.open(it, key, lang).bytes } else null }
            }.getOrNull() ?: return null
            text = SubtitleShift.decode(bytes) { SubtitleShift.legacyCharset(lang) }
            runCatching { file.writeText(text) }
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(30)?.forEach { it.delete() }
        }
        return com.fahadali.lumora.data.Transcript.parse(text).takeIf { it.isNotEmpty() }
    }

    /** "Missed that?": captions from the transcript until playback is back where it was (ms). */
    private var catchUpUntil: Long? = null

    private fun startCatchUp(fromMs: Long) {
        if (!settings.missedThat || isLive() || selectedText() != null || !transcript.hasFile) return
        catchUpUntil = maxOf(catchUpUntil ?: 0L, fromMs)
        handler.removeCallbacks(catchUpTick)
        handler.post(catchUpTick)
    }

    private val catchUpTick = object : Runnable {
        override fun run() {
            val until = catchUpUntil ?: return
            val pos = player.currentPosition
            // Caught up, or subtitles turned on: done.
            if (pos >= until || selectedText() != null) {
                stopCatchUp()
                return
            }
            binding.playerView.subtitleView?.setCues(transcript.at(pos).map { androidx.media3.common.text.Cue.Builder().setText(it.text).build() })
            handler.postDelayed(this, 100)
        }
    }

    private fun stopCatchUp() {
        if (catchUpUntil == null) return
        catchUpUntil = null
        handler.removeCallbacks(catchUpTick)
        if (selectedText() == null) binding.playerView.subtitleView?.setCues(emptyList())
    }

    private var saidShown: List<com.fahadali.lumora.data.Transcript.Line> = emptyList()

    /** Paused with the controls up: the last lines said; a tap plays from one (its words too, subtitles off). */
    private fun updateSaidCard() {
        val pos = player.currentPosition
        val lines = if (settings.missedThat && !player.playWhenReady && controlsShown && coverFor == null && recapFor == null && !isLive())
            transcript.last(3, pos).filter { pos - it.startMs < SAID_WINDOW_MS } else emptyList()
        if (lines.isEmpty()) {
            overlays.said = emptyList()
            saidShown = emptyList()
            return
        }
        // Over the controls' seek row and actions (it was part of their frame before M3E).
        if (overlays.said.isEmpty()) placeSaidCard()
        if (lines == saidShown) return
        saidShown = lines
        overlays.said = lines.map { PlayerOverlaysState.SaidLine(it.text.replace('\n', ' '), it.startMs, pos) }
    }

    /** A line of the said card: hear it again (with its words when subtitles are off). */
    private fun playSaidLine(l: PlayerOverlaysState.SaidLine) {
        startCatchUp(l.fromMs)
        player.seekTo((l.startMs - 300).coerceAtLeast(0))
        player.playWhenReady = true
        scheduleHide()
    }

    /** The running [play] and its stamp; anything older must not touch the player or the memory. */
    private var playJob: Job? = null
    private var playToken = 0

    private var mediaSession: androidx.media3.session.MediaSession? = null

    /** What the session shows for what's playing; see [updateMediaMetadata]. */
    private var sessionMetadata: androidx.media3.common.MediaMetadata? = null

    /**
     * The player the session talks to. Next / Previous are advertised only when there is somewhere
     * to go (a channel list always wraps; an episode queue stops at its ends) and are routed to
     * [zap], so a Buds double-tap changes channel or episode instead of doing nothing.
     */
    private val sessionPlayer: androidx.media3.common.Player by lazy {
        object : androidx.media3.common.ForwardingPlayer(player) {
            private fun canGo(delta: Int): Boolean {
                if (channels.size < 2) return false
                return !queueMode || index + delta in channels.indices
            }

            override fun getAvailableCommands(): Player.Commands =
                super.getAvailableCommands().buildUpon()
                    .removeIfUnavailable(Player.COMMAND_SEEK_TO_NEXT, canGo(1))
                    .removeIfUnavailable(Player.COMMAND_SEEK_TO_PREVIOUS, canGo(-1))
                    .build()

            private fun Player.Commands.Builder.removeIfUnavailable(command: Int, available: Boolean) =
                if (available) add(command) else remove(command)

            override fun getMediaMetadata(): androidx.media3.common.MediaMetadata =
                sessionMetadata ?: super.getMediaMetadata()

            override fun hasNextMediaItem() = canGo(1)
            override fun hasPreviousMediaItem() = canGo(-1)

            // A Buds tap, a watch or a headset is someone awake: a touch, for Bedtime's doze and
            // "Still watching?" (R1-03). Play there answers the question with Continue.
            override fun play() {
                noteTouch()
                if (stillWatchingFor != null) stillWatchingContinue() else super.play()
            }

            override fun pause() {
                noteTouch()
                super.pause()
            }

            override fun setPlayWhenReady(playWhenReady: Boolean) {
                noteTouch()
                if (playWhenReady && stillWatchingFor != null) stillWatchingContinue() else super.setPlayWhenReady(playWhenReady)
            }

            override fun seekTo(positionMs: Long) {
                noteTouch()
                super.seekTo(positionMs)
            }

            override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
                noteTouch()
                super.seekTo(mediaItemIndex, positionMs)
            }

            // A play button on an ended episode seeks it back to its start first: not under the question.
            override fun seekToDefaultPosition() {
                noteTouch()
                if (stillWatchingFor == null) super.seekToDefaultPosition()
            }

            override fun seekToDefaultPosition(mediaItemIndex: Int) {
                noteTouch()
                if (stillWatchingFor == null) super.seekToDefaultPosition(mediaItemIndex)
            }

            override fun seekBack() {
                noteTouch()
                super.seekBack()
            }

            override fun seekForward() {
                noteTouch()
                super.seekForward()
            }

            override fun seekToNext() {
                noteTouch()
                zap(1)
            }

            override fun seekToNextMediaItem() {
                noteTouch()
                zap(1)
            }

            override fun seekToPrevious() {
                noteTouch()
                zap(-1)
            }

            override fun seekToPreviousMediaItem() {
                noteTouch()
                zap(-1)
            }
        }
    }

    /**
     * What the Buds, a watch or the window shows for what's playing. Set just BEFORE the media
     * source, so ExoPlayer's own metadata change makes the session read it back.
     */
    private fun updateMediaMetadata(ch: ChannelEntity) {
        if (mediaSession == null) return
        val art = com.fahadali.lumora.data.stremio.TitleArt.logo(ch.url)
            ?: com.fahadali.lumora.data.stremio.TitleArt.backdrop(ch.url)
            ?: ch.logo
        sessionMetadata = androidx.media3.common.MediaMetadata.Builder()
            .setTitle(ch.name)
            .setArtist(ch.groupTitle?.takeIf { it.isNotBlank() })
            .setArtworkUri(art?.takeIf { it.isNotBlank() }?.let(android.net.Uri::parse))
            .build()
    }

    /**
     * A Stremio title / episode: use the stream picked on the details page, else the one used
     * last time, else ask every stream addon and take the best match (same addon / binge group as
     * the previous episode, like Stremio's autoplay). Null (with a message) when nothing plays.
     */
    /**
     * Sources that failed this session ([StreamItem.key]): no automatic pick offers them again (a
     * dead debrid link came straight back after Retry, and on the next open).
     */
    private val deadSources = HashSet<String>()
    /** This title's last source had expired: the next pick says so. */
    private var expiredFor: String? = null

    /** [s] failed for [ch]: never picked again by itself, and not remembered as its source. */
    private fun markDead(ch: ChannelEntity, s: StreamItem) {
        deadSources += s.key()
        if (stremioRepo.recall(ch.url)?.sameAs(s) == true) stremioRepo.forget(ch.url)
        if (lastStream?.sameAs(s) == true) lastStream = null
    }

    /** This title's last source sent an error clip: the next pick says so. */
    private var clipFor: String? = null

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
    private fun filmPosition(): Long = if (playingErrorClip()) startedAtMs ?: 0L else placeNow()

    /**
     * [playingErrorClip]: that source is dead. The next one starts where this one was meant to.
     * After a few in a row (a debrid service refusing this network sends one for every link), the
     * sources are shown instead of trying them all.
     */
    private fun skipErrorClip() {
        val ch = current ?: return
        val start = startedAtMs
        player.stop()
        pickedStreams.remove(ch.url)?.let { markDead(ch, it) }
        val skips = (clipSkips?.takeIf { it.first == ch.url }?.second ?: 0) + 1
        clipSkips = ch.url to skips
        pendingSeekMs = start?.takeIf { it > 0 }
        if (skips > MAX_CLIP_SKIPS) {
            showBuffering(false)
            errorText = getString(R.string.player_err_clips)
            setErrorShown(true)
            hideLoadingCover(fade = false)
            showSources()
            return
        }
        clipFor = ch.url
        play()
    }

    // ── A source that stops sending ──

    private val stall = StallWatch()
    private var stallFor: String? = null
    /** It has been ready since its source was set. */
    private var wasReady = false
    private var stallSkips: Pair<String, Int>? = null

    private val stallTick: Runnable = object : Runnable {
        override fun run() {
            val ch = current ?: return
            // Direct links of a film or an episode only: a torrent says how it is doing, live has its own rescue.
            val s = pickedStreams[ch.url]?.takeIf { it.direct && !isLocal(it) } ?: return
            if (!isStremio || isLive() || sourceSetFor != ch.url || errorShown) return
            val waiting = player.playWhenReady && !liveScrub.active && online() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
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
        val at = player.currentPosition.takeIf { it > 0 } ?: startedAtMs
        com.fahadali.lumora.data.PerfLog.log("source stalled at ${at ?: 0} ms: the next one")
        player.stop()
        pickedStreams.remove(ch.url)
        markDead(ch, s)
        pendingSeekMs = at?.takeIf { it > 0 }
        val skips = (stallSkips?.takeIf { it.first == ch.url }?.second ?: 0) + 1
        stallSkips = ch.url to skips
        if (skips > MAX_CLIP_SKIPS) {
            showBuffering(false)
            errorText = getString(R.string.player_err_video)
            setErrorShown(true)
            hideLoadingCover(fade = false)
            showSources()
            return
        }
        stallFor = ch.url
        play()
    }

    /** The server said the link is gone or refused (401 / 403 / 404 / 410): expired, not flaky. */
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
            error.errorCode in FORMAT_ERRORS -> getString(R.string.player_err_format)
            isLive() -> getString(R.string.playback_error)
            else -> getString(R.string.player_err_video)
        }
    }

    /** The last error's code, for Stream info (it no longer sits on the error card). */
    private var lastErrorCode: String? = null

    /**
     * The error card, with the centre controls out of its way. [other]: its second button.
     * [primary]: its first one instead of Retry (the no-source card's "Add addon", "Choose
     * source"...). Over the loading cover (R2-08, P56) the title's picture stays behind it; only
     * the cover's logo and status step back, so the card isn't written over them.
     */
    private fun setErrorShown(show: Boolean, other: Pair<String, () -> Unit>? = null, primary: Pair<String, () -> Unit>? = null) {
        if (show) endRecap(play = false)
        // A retry after this is no resume of its own (P62).
        if (show) endResumeOffer()
        val was = errorShown
        errorShown = show
        // The card replaces the opening screen (it has its own words and ways on).
        if (show) controlsUi.opening = false
        // The card (M3E, in the controls overlay): the centre controls step out of its way there.
        controlsUi.error = if (!show) null else {
            val (firstLabel, firstAct) = primary ?: (getString(R.string.retry) to { play() })
            PlayerControlsState.ErrorCard(errorText, firstLabel, firstAct, other?.first, other?.second)
        }
        if (coverFor != null && show != was) updateCoverContent()
        if (show) hidePostPlay(animate = false)
    }

    /**
     * The no-source card's way to another episode (R2-08, P56): the Episodes panel when the queue
     * has others, else the show's page. Null for a film, or nothing to go to.
     */
    private fun otherEpisodesAction(ch: ChannelEntity): Pair<String, () -> Unit>? {
        if (Stremio.parseKey(ch.url)?.first != Stremio.TYPE_SERIES && "/series/" !in ch.url) return null
        if (queueMode && channels.size > 1) return getString(R.string.r2p_other_episodes) to { showEpisodes() }
        val detailsId = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }?.detailsChannelId ?: return null
        return getString(R.string.r2p_other_episodes) to {
            startActivity(com.fahadali.lumora.ui.details.DetailsActivity.intent(this, detailsId))
            finish()
        }
    }

    /** "S1 · E4" (R2-08's own wording), or null when it isn't an episode with a number. */
    private fun r2EpisodeLabel(url: String, item: QueueItem?): String? =
        episodeNumbers(url, item)?.let { (season, episode) ->
            if (season != null) getString(R.string.r2p_episode_se, season, episode) else getString(R.string.r2p_episode_e, episode)
        }

    /** Online at all (any network that reaches the internet). Unknown: yes. */
    private fun online(): Boolean = try {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        if (cm == null) true else cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (e: Exception) {
        true
    }

    /** The error card's second button: other sources (Stremio), or the next channel (live). */
    private fun otherAction(): Pair<String, () -> Unit>? = when {
        isStremio -> getString(R.string.player_other_sources) to { showSources() }
        !queueMode && channels.size > 1 -> getString(R.string.next_channel) to { zap(1) }
        else -> null
    }

    /** A file on the phone (Downloads), not an addon's link. */
    private fun isLocal(s: StreamItem) = QueuePlay.isLocal(s)

    private suspend fun resolveStremio(ch: ChannelEntity, token: Int): ChannelEntity? {
        val (type, id) = Stremio.parseKey(ch.url) ?: return null
        // A source found ahead (the credits of the one before): only while it's fresh, debrid
        // links expire.
        preloadedAt[ch.url]?.let { at ->
            if (System.currentTimeMillis() - at > PRELOAD_FRESH_MS) pickedStreams.remove(ch.url)
            preloadedAt.remove(ch.url)
        }
        // Long-press › Choose source on an episode (R2-08, P58): no automatic pick for it, the
        // Sources panel instead, over its cover; a pick there plays it.
        if (chooseSourceFor == ch.url) {
            chooseSourceFor = null
            pickedStreams.remove(ch.url)
            preloadedUrls.remove(ch.url)
            preloadedAt.remove(ch.url)
            if (token != playToken) return null
            showBuffering(false)
            showStatus(getString(R.string.r2p_choose_a_source))
            showSources(choosing = true)
            return null
        }
        val preloaded = preloadedUrls.remove(ch.url)
        val auto = pickedStreams[ch.url] == null || preloaded
        var outcome: com.fahadali.lumora.data.stremio.PickOutcome? = null
        val s = pickedStreams[ch.url] ?: run {
            setSpinner(true)
            showStatus(getString(R.string.stremio_finding_source), busy = true)
            val hint = (lastStream ?: stremioRepo.recall(ch.url).takeIf { ch.url != freshUrl })?.takeIf { it.key() !in deadSources }
            freshUrl = null
            // How it went too (P56): the card below says why nothing plays.
            stremioRepo.autoPickOutcome(type, id, hint, exclude = deadSources.toSet()) { answered, total ->
                // The loading cover says how far the search is.
                runOnUiThread { if (current === ch && token == playToken) showStatus(getString(R.string.stremio_searching_n, answered, total), busy = true) }
            }.also { outcome = it }.stream
        }
        if (s == null || !s.playable) {
            // Zapped away, or another source picked, while the addons answered: not what's on screen.
            if (token != playToken) return null
            if (outcome?.needsChoice == true) {
                showBuffering(false)
                showStatus(getString(R.string.r2p_choose_a_source))
                showSources(choosing = true)
                return null
            }
            showNoSource(ch, type, id, outcome, token)
            return null
        }
        // An older auto-pick must not overwrite the source the user has just chosen by hand.
        if (token != playToken) return null
        pickedStreams[ch.url] = s
        // A downloaded file is no source to offer next time online, nor to the next episode.
        if (!isLocal(s)) {
            lastStream = s
            stremioRepo.remember(ch.url, s)
        }
        // Picked for you: say which (Sources in the player changes it). The loading cover always says.
        if (current === ch && (auto || coverFor == ch.url)) {
            val label = com.fahadali.lumora.data.stremio.SourcePrefs.label(s)
            showStatus(
                when {
                    expiredFor == ch.url -> getString(R.string.player_last_expired, label)
                    clipFor == ch.url -> getString(R.string.player_source_clip, label)
                    stallFor == ch.url -> getString(R.string.player_source_stalled, label)
                    else -> getString(R.string.source_auto_picked, label)
                }
            )
        }
        if (expiredFor == ch.url) expiredFor = null
        if (clipFor == ch.url) clipFor = null
        if (stallFor == ch.url) stallFor = null
        // Only the current start may drop the torrent: an older one was stopping the torrent the
        // user had just picked by hand.
        if (s.direct && token == playToken) app.torrentsIfStarted?.stop()
        val url = if (s.direct) s.url!! else streamTorrent(s, ch) ?: return null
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

    /**
     * Nothing to play for [ch] (R2-08, P56), said as it is, over the title's own picture (the
     * loading cover stays up behind the card):
     *  - no stream addon serves it: "No stream addon for this title" + Add addon;
     *  - every addon failed, or the phone is offline: "Couldn't reach your addons" + Retry;
     *  - an episode not out yet: "S1 · E4 comes out Mon 26 Oct" + Other episodes;
     *  - else the addons simply have nothing: "No sources for S1 · E4 yet" + Choose source (the
     *    panel, everything there is) and Other episodes.
     */
    private suspend fun showNoSource(ch: ChannelEntity, type: String, id: String, outcome: com.fahadali.lumora.data.stremio.PickOutcome?, token: Int) {
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        val label = r2EpisodeLabel(ch.url, item)
        val episodes = otherEpisodesAction(ch)
        // When it comes out, from the show's meta (the copy kept will do; never long).
        val airs = if (type == Stremio.TYPE_SERIES && outcome?.allFailed != true && outcome?.addons != 0) {
            try {
                kotlinx.coroutines.withTimeoutOrNull(NO_SOURCE_META_WAIT_MS) {
                    val meta = stremioRepo.meta(Stremio.TYPE_SERIES, seriesIdOf(ch, id), saved = true)
                    meta?.videos?.firstOrNull { it.id == id }?.released
                }?.let(com.fahadali.lumora.data.AirDates::parse)?.takeIf { com.fahadali.lumora.data.AirDates.upcoming(it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        } else null
        if (token != playToken || current !== ch) return
        showBuffering(false)
        setSpinner(false)
        val offline = !online()
        when {
            !offline && outcome != null && outcome.addons == 0 -> {
                errorText = getString(R.string.r2p_no_stream_addon)
                setErrorShown(true, primary = getString(R.string.addon_add) to {
                    com.fahadali.lumora.ui.settings.SettingsActivity.open(this, com.fahadali.lumora.ui.settings.SettingsActivity.Page.ADDONS)
                })
            }
            offline || outcome?.allFailed == true -> {
                errorText = getString(R.string.sources_unreachable)
                setErrorShown(true)
            }
            airs != null -> {
                val day = android.text.format.DateUtils.formatDateTime(
                    this, airs,
                    android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY or
                        android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
                )
                errorText = getString(R.string.r2p_card_comes_out, label ?: com.fahadali.lumora.ui.common.Titles.clean(ch.name), day)
                setErrorShown(true, primary = episodes ?: (getString(R.string.close) to { finish() }))
            }
            else -> {
                errorText = getString(R.string.r2p_card_none_for, label ?: com.fahadali.lumora.ui.common.Titles.clean(ch.name))
                setErrorShown(true, other = episodes, primary = getString(R.string.r2p_choose_source) to { showSources() })
            }
        }
    }

    /** The show's id for an episode of [ch] ("tt…:1:4" -> its show): the page's own, else cut from the id. */
    private suspend fun seriesIdOf(ch: ChannelEntity, episodeId: String): String {
        val detailsId = queueItems.firstOrNull { it.url == ch.url }?.detailsChannelId
        val page = detailsId?.let { id ->
            try {
                repo.getChannel(id)?.url?.let { Stremio.parseKey(it) }?.takeIf { it.first == Stremio.TYPE_SERIES }?.second
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        return page ?: Stremio.showIdOf(episodeId)
    }

    private val torrentTick: Runnable = object : Runnable {
        override fun run() {
            if (player.playbackState != Player.STATE_BUFFERING) return
            app.torrentsIfStarted?.status()?.let { showTorrentStatus(it) }
            handler.postDelayed(this, 1000)
        }
    }

    /** Torrent source: start the built-in engine and show its progress until the opening is ready. */
    private suspend fun streamTorrent(s: StreamItem, ch: ChannelEntity): String? {
        setErrorShown(false)
        setSpinner(true)
        return runCatching {
            app.torrents.prepare(s.infoHash!!, s.fileIdx, s.trackers.orEmpty()) { st ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    if (current === ch) showTorrentStatus(st, opening = true)
                }
            }
        }.getOrElse { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            // Zapped away, or another source picked for this title (its start stopped this torrent):
            // not what's loading now, so no error over it (and its cover stays up).
            if (current !== ch || pickedStreams[ch.url] !== s) return null
            // A torrent that can't be opened won't be picked again by itself.
            markDead(ch, s)
            pickedStreams.remove(ch.url)
            showBuffering(false)
            errorText = getString(R.string.torrent_failed, e.message ?: e.javaClass.simpleName)
            setErrorShown(true, otherAction())
            hideLoadingCover(fade = false)
            null
        }
    }

    /** [opening]: numbers for the opening pieces (prepare), not the whole file (the tick after it). */
    private fun showTorrentStatus(st: com.fahadali.lumora.data.torrent.TorrentEngine.Status, opening: Boolean = false) {
        val text = when (st) {
            com.fahadali.lumora.data.torrent.TorrentEngine.Status.FindingPeers -> getString(R.string.torrent_finding_peers)
            is com.fahadali.lumora.data.torrent.TorrentEngine.Status.Downloading -> getString(
                R.string.torrent_progress, st.peers,
                android.text.format.Formatter.formatShortFileSize(this, st.bytesPerSecond), st.percent,
            )
        }
        // The opening's share fills the logo; the last stretch is left for the player's buffer.
        // (Finding peers: nothing to go by, the fill's wave keeps running on its own.)
        if (opening && coverFor != null && st is com.fahadali.lumora.data.torrent.TorrentEngine.Status.Downloading) {
            coverProgress(minOf(st.percent / 100f, 0.9f))
        }
        showStatus(text)
    }

    /** The Sources panel's searches (one per addon, and its retries): stopped when the panel goes. */
    private val sourcesJobs = ArrayList<Job>()

    /**
     * Stremio: every addon's sources for what's playing; picking one switches and keeps the position.
     * R2-08 (P55) gives it the rules the Sources sheet got in W1-J. It opens at once and fills in as
     * each addon answers ([com.fahadali.lumora.data.stremio.StremioRepository.streamResults]: an addon
     * that failed no longer looks like one with nothing), in THE order (SourcePrefs: quality cap,
     * pinned addons, best first), camera copies behind a "Show N hidden" row, a chip per addon with
     * its state (its count; a spinner while it's asked; ⚠ when it didn't answer, a tap asks it
     * again) and per quality, the one playing ticked. Rows are keyed by [StreamItem.key] and move,
     * they're never rebuilt; until a finger is on the list it re-ranks at most every 220 ms, and
     * from then on its order holds: later answers collect under "3 more · Re-sort". Honest ends
     * ("No sources for this one yet", "Couldn't reach your addons", "2 addons didn't answer"), each
     * with its one action. Laid out like the title page's Sources sheet: the search field first,
     * with the sort / filters menu at its end (SourcePrefs' sort, kept for next time; Source
     * filters in Settings, the list follows a change made there), then the chips.
     * [choosing]: opened instead of an automatic pick (an episode's long-press › Choose source);
     * put away with no pick, the card offers it again, or the best source.
     */
    private fun showSources(choosing: Boolean = false) {
        val ch = current ?: return
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        val prefs = settings.prefs
        val repo = stremioRepo
        sourcesJobs.forEach { it.cancel() }
        sourcesJobs.clear()
        val streamAddons = repo.streamSources(type)
        val names = streamAddons.map { it.manifest.name }.distinct()
        val total = streamAddons.size
        // Two addons can share a name (Torrentio set up twice): their answers are merged.
        val results = HashMap<String, List<StreamItem>>()
        val failed = LinkedHashMap<String, MutableList<com.fahadali.lumora.data.stremio.Addon>>()
        val asking = HashMap<String, Int>()
        // Each stream's info worked out once (render runs on every answer and every keystroke).
        val infos = HashMap<StreamItem, com.fahadali.lumora.data.stremio.StreamInfo>()
        var answered = 0
        var showHidden = false
        var addonFilter: String? = null
        var qualityFilter: Int? = null
        var query = ""
        var toTop = false
        val held = HeldOrder<String>()
        // What the list shows now, in order (what a finger holds), and what each row stands for.
        var onScreen: List<String> = emptyList()
        var byKey: Map<String, StreamItem> = emptyMap()
        val notes = HashMap<String, () -> Unit>()
        lateinit var live: PlayerSheet.Live
        lateinit var ask: () -> Unit
        lateinit var retry: (String) -> Unit

        fun qualityName(r: Int) = when (r) { 4 -> "4K"; 3 -> "1080p"; 2 -> "720p"; else -> "SD" }

        fun render() {
            if (!live.isShowing) return
            val playing = pickedStreams[ch.url]
            val metered = app.isMetered()
            fun info(s: StreamItem) = infos.getOrPut(s) { com.fahadali.lumora.data.stremio.StreamInfo.of(s) }
            val all = results.values.flatten().filter { it.playable }.map { it to info(it) }
            val (visible, hidden) = com.fahadali.lumora.data.stremio.SourcePrefs.visible(prefs, all, metered, reveal = showHidden)
            val counts = visible.groupingBy { it.first.addonName }.eachCount()
            if (addonFilter != null && (counts[addonFilter] ?: 0) == 0) addonFilter = null
            val byAddon = visible.filter { addonFilter == null || it.first.addonName == addonFilter }
            val qualities = byAddon.map { it.second.resolution }.filter { it > 0 }.distinct().sortedDescending()
            if (qualityFilter != null && qualityFilter !in qualities) qualityFilter = null
            val pins = com.fahadali.lumora.data.stremio.SourcePrefs.pinned(prefs, repo.profileId)
            val ranked = byAddon
                .filter { qualityFilter == null || it.second.resolution == qualityFilter }
                .filter { (s, i) -> com.fahadali.lumora.data.stremio.SourceQuery.matches(query, i.title, s.name, s.title, s.filename, s.addonName, i.quality) }
                .sortedWith(com.fahadali.lumora.data.stremio.SourcePrefs.comparator(prefs, pins, metered))
            // One row per source (two addons can send the same link): the better ranked one.
            val keyed = LinkedHashMap<String, Pair<StreamItem, com.fahadali.lumora.data.stremio.StreamInfo>>()
            ranked.forEach { keyed.putIfAbsent(it.first.key(), it) }
            val (kept, later) = held.arrange(keyed.keys.toList())
            onScreen = kept + later
            byKey = keyed.mapValues { it.value.first }
            fun item(k: String): PlayerSheet.LiveRow {
                val (s, i) = keyed.getValue(k)
                val (badges, text) = sourceLabel(s, i)
                return PlayerSheet.LiveRow(k, text, checked = playing != null && s.sameAs(playing), badges = badges,
                    filename = (s.filename ?: i.title).takeIf { it != i.displayTitle })
            }
            val rows = ArrayList<PlayerSheet.LiveRow>()
            kept.forEach { rows += item(it) }
            if (later.isNotEmpty()) {
                rows += PlayerSheet.LiveRow(
                    ROW_RESORT, resources.getQuantityString(R.plurals.r2p_sources_more, later.size, later.size), PlayerSheet.RowKind.ACTION,
                )
                later.forEach { rows += item(it) }
            }
            // Nothing in yet: the shape of what's coming, not an empty panel.
            if (all.isEmpty() && answered < total) repeat(3) { rows += PlayerSheet.LiveRow("$ROW_PLACEHOLDER$it", "", PlayerSheet.RowKind.PLACEHOLDER) }
            if (keyed.isEmpty() && byAddon.isNotEmpty() && query.isNotBlank()) {
                rows += PlayerSheet.LiveRow(ROW_NO_MATCH, getString(R.string.sources_no_match, query.trim()), PlayerSheet.RowKind.NOTE)
            }
            if (hidden > 0) {
                rows += PlayerSheet.LiveRow(ROW_HIDDEN, resources.getQuantityString(R.plurals.player_sources_hidden, hidden, hidden), PlayerSheet.RowKind.ACTION)
            }
            // How it ended, in plain words, with the one thing to do about it.
            notes.clear()
            val end = SourcesEnd.of(total, answered, failed.values.sumOf { it.size }, all.size)
            fun note(key: String, text: CharSequence, action: CharSequence, run: () -> Unit) {
                rows += PlayerSheet.LiveRow(key, text, PlayerSheet.RowKind.NOTE, action = action)
                notes[key] = run
            }
            val retryFailed = { failed.keys.toList().forEach { retry(it) } }
            val someFailed = resources.getQuantityString(R.plurals.r2p_sources_some_failed, end.someFailed, end.someFailed)
            when {
                end.noAddons -> note(ROW_END, getString(R.string.r2p_no_stream_addon), getString(R.string.addon_add)) {
                    com.fahadali.lumora.ui.settings.SettingsActivity.open(this, com.fahadali.lumora.ui.settings.SettingsActivity.Page.ADDONS)
                }
                end.allFailed -> note(ROW_END, getString(R.string.sources_unreachable), getString(R.string.retry)) { ask() }
                end.noneFound && end.someFailed > 0 ->
                    note(ROW_END, getString(R.string.r2p_sources_none_yet) + "\n" + someFailed, getString(R.string.retry), retryFailed)
                end.noneFound -> note(ROW_END, getString(R.string.r2p_sources_none_yet), getString(R.string.sources_try_again)) { ask() }
                !end.searching && end.someFailed > 0 -> note(ROW_PARTIAL, someFailed, getString(R.string.retry), retryFailed)
            }
            // Chips: All, each addon's (with its state while it has nothing to show), then the qualities.
            val chips = ArrayList<PlayerSheet.LiveChip>()
            if (names.count { (counts[it] ?: 0) > 0 } > 1) {
                chips += PlayerSheet.LiveChip(CHIP_ALL, getString(R.string.all_sources), on = addonFilter == null)
            }
            if (total > 1) names.forEach { n ->
                val c = counts[n] ?: 0
                chips += when {
                    c > 0 -> PlayerSheet.LiveChip(CHIP_ADDON + n, "$n  $c", on = addonFilter == n)
                    (asking[n] ?: 0) > 0 -> PlayerSheet.LiveChip(CHIP_ADDON + n, n, state = PlayerSheet.ChipState.ASKING)
                    n in failed -> PlayerSheet.LiveChip(CHIP_ADDON + n, n, state = PlayerSheet.ChipState.FAILED)
                    else -> PlayerSheet.LiveChip(CHIP_ADDON + n, "$n  0", state = PlayerSheet.ChipState.EMPTY)
                }
            }
            if (qualities.size > 1) qualities.forEach { r ->
                chips += PlayerSheet.LiveChip(CHIP_QUALITY + r, qualityName(r), on = qualityFilter == r, state = PlayerSheet.ChipState.QUALITY)
            }
            val status = if (answered < total) getString(R.string.player_sources_asking, answered, total) else null
            live.update(rows, status, chips, search = true, toTop = toTop)
            toTop = false
        }

        // The first answer and the last at once; between them at most one re-rank per 220 ms.
        var batchPending = false
        val batch = Runnable {
            batchPending = false
            render()
        }
        fun onAnswer(r: com.fahadali.lumora.data.stremio.StremioRepository.AddonResult) {
            val name = r.addon.manifest.name
            answered++
            asking[name] = ((asking[name] ?: 1) - 1).coerceAtLeast(0)
            when (r) {
                is com.fahadali.lumora.data.stremio.StremioRepository.AddonResult.Ok -> results[name] = results[name].orEmpty() + r.items
                is com.fahadali.lumora.data.stremio.StremioRepository.AddonResult.Failed -> failed.getOrPut(name) { ArrayList() } += r.addon
            }
            if (answered == 1 || answered >= total) {
                handler.removeCallbacks(batch)
                batchPending = false
                render()
            } else if (!batchPending) {
                batchPending = true
                handler.postDelayed(batch, SOURCES_BATCH_MS)
            }
        }
        ask = {
            sourcesJobs.forEach { it.cancel() }
            sourcesJobs.clear()
            handler.removeCallbacks(batch)
            batchPending = false
            results.clear()
            failed.clear()
            asking.clear()
            streamAddons.forEach { asking[it.manifest.name] = (asking[it.manifest.name] ?: 0) + 1 }
            answered = 0
            held.release()
            toTop = true
            render()
            sourcesJobs += lifecycleScope.launch { repo.streamResults(type, id).collect { onAnswer(it) } }
        }
        // Just that addon, asked again (its chip, or "2 addons didn't answer · Retry").
        retry = { name ->
            failed.remove(name)?.let { again ->
                answered -= again.size
                asking[name] = (asking[name] ?: 0) + again.size
                render()
                again.forEach { a -> sourcesJobs += lifecycleScope.launch { onAnswer(repo.streamResultFrom(a, type, id)) } }
            }
        }
        live = sheet.live(
            getString(R.string.sources),
            onChip = { key ->
                val n = key.removePrefix(CHIP_ADDON)
                if (key.startsWith(CHIP_ADDON) && n in failed && results[n].orEmpty().none { it.playable }) retry(n)
                else {
                    when {
                        key == CHIP_ALL -> addonFilter = null
                        key.startsWith(CHIP_ADDON) -> addonFilter = if (addonFilter == n) null else n
                        key.startsWith(CHIP_QUALITY) -> key.removePrefix(CHIP_QUALITY).toIntOrNull()?.let { r ->
                            qualityFilter = if (qualityFilter == r) null else r
                        }
                    }
                    // Another filter is a new list: ranked afresh, from its top.
                    held.release()
                    toTop = true
                    render()
                }
            },
            onPick = { row ->
                when (row.kind) {
                    PlayerSheet.RowKind.ITEM -> {
                        val pick = byKey[row.key]
                        if (pick != null) playSource(ch, pick)
                        pick != null
                    }
                    PlayerSheet.RowKind.ACTION -> {
                        if (row.key == ROW_HIDDEN) showHidden = true
                        if (row.key == ROW_RESORT) {
                            held.release()
                            toTop = true
                        }
                        render()
                        false
                    }
                    else -> {
                        notes[row.key]?.invoke()
                        false
                    }
                }
            },
            onQuery = { q ->
                query = q
                // A new search is a new list.
                held.release()
                toTop = true
                render()
            },
            // The first finger on the list: what's on screen keeps its place from now on.
            onTouched = { held.hold(onScreen) },
            // The Sources sheet's sort / filters menu, at the end of the search field.
            sort = PlayerSheet.SortMenu(
                description = getString(R.string.sources_sort),
                choices = listOf(
                    PlayerSheet.SortChoice(com.fahadali.lumora.data.stremio.SourcePrefs.SORT_BEST, getString(R.string.sources_sort_best)),
                    PlayerSheet.SortChoice(com.fahadali.lumora.data.stremio.SourcePrefs.SORT_SIZE, getString(R.string.sources_sort_size)),
                    PlayerSheet.SortChoice(com.fahadali.lumora.data.stremio.SourcePrefs.SORT_SEEDERS, getString(R.string.sources_sort_seeders)),
                ),
                current = { com.fahadali.lumora.data.stremio.SourcePrefs.sortBy(prefs) },
                onSort = { key ->
                    prefs.edit().putString(com.fahadali.lumora.data.stremio.SourcePrefs.KEY_SORT, key).apply()
                    // A new order: from the top, ranked afresh.
                    held.release()
                    toTop = true
                    render()
                },
                filtersLabel = getString(R.string.sources_filters),
                onFilters = {
                    com.fahadali.lumora.ui.settings.SettingsActivity.open(
                        this, com.fahadali.lumora.ui.settings.SettingsActivity.Page.SOURCE_FILTERS,
                    )
                    held.release()
                    toTop = true
                },
            ),
        )
        // Filters changed in Settings while the panel stays open under it: the list follows.
        val prefsWatch = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != null && (key.startsWith("source_") || key.startsWith("torrents_"))) render()
        }
        prefs.registerOnSharedPreferenceChangeListener(prefsWatch)
        live.onGone = {
            sourcesJobs.forEach { it.cancel() }
            sourcesJobs.clear()
            handler.removeCallbacks(batch)
            prefs.unregisterOnSharedPreferenceChangeListener(prefsWatch)
        }
        if (choosing) live.onDismissed = {
            // Put away without a pick: nothing plays, so the card says so and offers both ways on.
            if (current === ch && pickedStreams[ch.url] == null && !isFinishing) {
                val label = r2EpisodeLabel(ch.url, queueItems.getOrNull(index)?.takeIf { it.url == ch.url })
                showBuffering(false)
                errorText = getString(R.string.r2p_card_pick_one, label ?: com.fahadali.lumora.ui.common.Titles.clean(ch.name))
                setErrorShown(
                    true,
                    other = getString(R.string.r2p_play_best) to { play() },
                    primary = getString(R.string.r2p_choose_source) to { showSources() },
                )
            }
        }
        ask()
    }

    /**
     * A source picked in the panel: it plays, from where the film is. A start point still waiting
     * wins (an error clip's, an expired link's); a title whose stream isn't in the player yet (the
     * cover over the one before) starts at its own resume point.
     */
    private fun playSource(ch: ChannelEntity, pick: StreamItem) {
        val pos = pendingSeekMs ?: if (sourceSetFor == ch.url) filmPosition() else null
        pickedStreams[ch.url] = pick
        lastStream = pick
        setErrorShown(false)
        pendingSeekMs = pos?.takeIf { !isLive() && it > 0 }
        play()
    }

    /**
     * A source in the panel: its words (meta text over its name, "4K · DV · 5.1"), in the order they
     * matter (quality, HDR / Dolby Vision, surround, audio, Atmos, the release, Instant, P2P: the
     * line ends with what doesn't fit), then its name over its grey stats (the second line).
     */
    private fun sourceLabel(s: StreamItem, i: com.fahadali.lumora.data.stremio.StreamInfo): Pair<List<CharSequence>, CharSequence> {
        val badges = ArrayList<CharSequence>(8)
        i.quality?.let { badges += it }
        i.tags.filterTo(badges) { it == "DV" || it.startsWith("HDR") }
        i.channels?.let { badges += it }
        i.audio?.let { badges += it }
        if ("Atmos" in i.tags) badges += "Atmos"
        i.tags.filterTo(badges) { it == "REMUX" || it == "BluRay" || it == "WEB-DL" || it == "WEBRip" || it == "CAM" }
        if (i.cached == true) badges += getString(R.string.sources_instant)
        if (s.torrent) badges += "P2P"
        val stats = listOfNotNull(i.size, i.seeds?.let { PlayerSheet.SEEDS_MARK + it }, s.addonName).joinToString("   ")
        val text = if (stats.isNotBlank()) i.displayTitle + "\n" + stats else i.displayTitle
        return badges to text
    }

    /** Subtitles from the user's Stremio subtitle addons (OpenSubtitles v3 by default): no API key needed. */
    /** The item whose audio language was already settled (once per video, so a manual pick sticks). */
    private var audioSettledFor: String? = null

    /**
     * Your audio language, strictly: when the video has a track in it, that one plays, even if the
     * file marks another (often French / Spanish dubs) as its default.
     */
    private fun enforceAudioLanguage(tracks: androidx.media3.common.Tracks) {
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
                    .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, i))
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

    private fun textLanguage(): String? = sessionText ?: settings.subtitleLanguage

    /** Subtitles on, the addons' ones wanted (Settings › Subtitles and audio), a Stremio title. */
    private fun wantsAutoSubs(ch: ChannelEntity) = (sessionSubs ?: settings.subtitlesOn) &&
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).getBoolean("subtitles_auto", true) &&
        Stremio.parseKey(ch.url) != null

    /** The addons' subtitles for the title playing (asked once per title, see [play]). */
    private var addonSubs: kotlinx.coroutines.Deferred<List<com.fahadali.lumora.data.stremio.SubtitleItem>>? = null
    private var addonSubsFor: String? = null

    /** [addonSubs]' answer once it's in, for the title it's for (the Subtitles list reads it at once). */
    private var addonSubsReady: Pair<String, List<com.fahadali.lumora.data.stremio.SubtitleItem>>? = null

    /** Subtitles from an addon that are out of step find their place by listening ([SubtitleLineUp]). */
    private val lineUp by lazy {
        SubtitleLineUp(lifecycleScope, sound.ear, settings.prefs, object : SubtitleLineUp.Host {
            override fun showing(): String? {
                val ch = current ?: return null
                if (isLive() || sourceSetFor != ch.url || playingErrorClip() || C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes) return null
                val id = selectedText()?.id
                val from = subtitles.sourceOf(id)
                // Made for exactly this file: in step already.
                if (readyAddonSubs(ch.url)?.any { it.url == from && it.exact } == true) return null
                return subtitles.unmoved(id)
            }

            override fun known(id: String): String? {
                val ch = current ?: return null
                val file = pickedStreams[ch.url]?.let { com.fahadali.lumora.data.stremio.WrongVideos.ids(it).first() } ?: ch.url
                return SubtitleLineUp.word(subtitles.sourceOf(id) ?: return null, ch.url, file)
            }

            override suspend fun lines(id: String) = subtitles.linesOf(id)
            override fun move(id: String, laterMs: Long, scale: Double) = subtitles.lineUp(id, laterMs, scale)
        })
    }

    /** The same, held against the file that plays: what was made for exactly it comes first. */
    private val fileSubs by lazy { FileSubtitles(lifecycleScope, app.http) { stremioRepo } }

    /** Under a subtitle's name: why it fits this file, and the release it was made for. */
    private fun subtitleLine(s: com.fahadali.lumora.data.stremio.SubtitleItem): String {
        val why = when (fileSubs.fit(s)) {
            com.fahadali.lumora.data.stremio.SubtitleMatch.Fit.EXACT -> getString(R.string.subs_fit_exact)
            com.fahadali.lumora.data.stremio.SubtitleMatch.Fit.RELEASE -> getString(R.string.subs_fit_release)
            else -> null
        }
        return listOfNotNull(why, s.release).joinToString("") { "\n$it" }
    }

    private fun startAddonSubs(ch: ChannelEntity) {
        if (addonSubsFor == ch.url && addonSubs != null) return
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        addonSubsFor = ch.url
        addonSubsReady = null
        val url = ch.url
        addonSubs = lifecycleScope.async {
            val list = try {
                stremioRepo.subtitles(type, id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            // Put in order here, not at the first look on the screen's thread.
            kotlinx.coroutines.withContext(Dispatchers.Default) { fileSubs.ranked(list) }
            if (addonSubsFor == url) addonSubsReady = url to list
            list
        }
    }

    /** The addons' subtitles for [url] when they're in; null while they're asked for (or never were). */
    private fun readyAddonSubs(url: String): List<com.fahadali.lumora.data.stremio.SubtitleItem>? =
        addonSubsReady?.takeIf { it.first == url }?.second?.let(fileSubs::ranked)

    /**
     * The subtitle files that go in with [ch]'s stream: the ones the user added (they survive a
     * source switch and the HLS fallback) and the addons' best match for the subtitle language, if
     * it's back within [AUTO_SUBS_WAIT_MS] (usually long before the source is). Not marked default:
     * [maybeAutoSubtitles] decides at READY, when the video's own tracks are known.
     */
    private suspend fun sideSubtitles(ch: ChannelEntity, target: ChannelEntity): List<androidx.media3.common.MediaItem.SubtitleConfiguration> {
        subtitles.keepFor(ch.url)
        val title = Stremio.parseKey(ch.url)
        if (title == null) fileSubs.clear()
        else if (fileSubs.playing(target, pickedStreams[ch.url] ?: lastStream, title.first, title.second, ask = wantsAutoSubs(ch))) subtitles.dropAuto()
        val waiting = addonSubs?.takeIf { addonSubsFor == ch.url }
        if (subtitles.auto == null && waiting != null && wantsAutoSubs(ch)) {
            val want = textLanguage()
            fileSubs.best(waiting, AUTO_SUBS_WAIT_MS) { com.fahadali.lumora.data.Lang.same(it.lang, want) }
                ?.let { best ->
                    val (uri, mime) = subtitles.prepared(android.net.Uri.parse(best.url), best.lang, AUTO_ZIP_WAIT_MS)
                    if (current === ch) subtitles.setAuto(subtitles.configFor(uri, best.lang, SubtitleController.AUTO + best.lang, default = false, mime = mime), from = best.url)
                }
        }
        return subtitles.configs()
    }

    /** Empty for a track that doesn't say ("und" was read out as its language). */
    private fun languageName(lang: String?): String =
        lang?.takeIf { it != C.LANGUAGE_UNDETERMINED }?.let { runCatching { Locale.forLanguageTag(it).displayLanguage }.getOrNull()?.takeIf { n -> n.isNotBlank() } ?: it }.orEmpty()

    /**
     * READY, once per video, subtitles on: the video's own track in your language wins (it's timed
     * to this very file); else the addons' one that came in with the stream is chosen; else (it
     * wasn't back in time) the best one is added now, as before. Says which, when it's the addons'.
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
        val own = find { g, i -> SubtitleController.AUTO !in idOf(g, i) && SubtitleController.SIDELOADED !in idOf(g, i) && same(g.getTrackFormat(i).language) }
        val auto = find { g, i -> SubtitleController.AUTO in idOf(g, i) }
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
                val subs = addonSubs?.takeIf { addonSubsFor == ch.url }?.await()
                    ?: try { stremioRepo.subtitles(type, id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
                if (current !== ch) return@launch
                val best = fileSubs.ranked(subs).firstOrNull { same(it.lang) } ?: return@launch
                subtitles.attach(android.net.Uri.parse(best.url), best.lang, quiet = true)
                showBanner(getString(R.string.subs_auto_loaded, languageName(best.lang)))
            }
        }
    }

    // ── Screen lock ──

    /** Locked (the top bar's Lock): nothing on the screen reacts until unlocked (bed, kids). */
    private var locked = false

    /** The way out of the lock goes again (it fades on the motion scheme's spring). */
    private val hideUnlock = Runnable { controlsUi.unlockShown = false }

    private fun lock() {
        locked = true
        binding.gestureLayer.locked = true
        if (sheet.isOpen) sheet.close(notify = false)
        if (::drawer.isInitialized && drawer.isOpen) drawer.close()
        setControlsVisible(false)
        hideUpNext()
        hidePostPlay()
        // Turning the phone over in bed mustn't flip the picture either.
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED
        showBanner(getString(R.string.screen_locked))
        showUnlock()
    }

    /** [quiet]: no notice, no controls (entering PiP, leaving). */
    private fun unlock(quiet: Boolean = false) {
        if (!locked) return
        locked = false
        binding.gestureLayer.locked = false
        handler.removeCallbacks(hideUnlock)
        controlsUi.unlockShown = false
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (!quiet) {
            showBanner(getString(R.string.screen_unlocked))
            setControlsVisible(true)
        }
    }

    /**
     * The way out (M3E, in the controls overlay): a tonal button exactly where Lock is in the top
     * bar, so the finger that locked it finds it again; for [UNLOCK_SHOWN_MS] after any tap on a
     * locked screen.
     */
    private fun showUnlock() {
        controlsUi.unlockShown = true
        handler.removeCallbacks(hideUnlock)
        handler.postDelayed(hideUnlock, UNLOCK_SHOWN_MS)
    }

    override fun onLockedTap() = showUnlock()

    // ── Live rescue: failover, From the start ──

    private val rescue by lazy { LiveRescue(settings.prefs) }
    /** Feeds tried since the last switch the user made (a rescue never goes round in circles). */
    private val rescueTried = HashSet<String>()
    private var rescuing = false
    /** The playing channel's backup (looked up when it starts), when it isn't in the list. */
    private var backupChannel: ChannelEntity? = null
    private val stallCheck = Runnable { if (player.playbackState == Player.STATE_BUFFERING && isLive()) rescueLive() }
    /** Playing well for a while: every feed may be tried again later. */
    private val forgetTried = Runnable { rescueTried.clear() }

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
        var at = channels.indexOfFirst { it.url == next.url }
        if (at < 0) {
            // The backup lives in another group: it joins this list after the channel.
            channels = channels.toMutableList().apply { add(index + 1, next) }
            at = index + 1
        }
        rescuing = true
        jumpTo(at)
        showBanner(getString(R.string.live_switched, next.name), long = true)
        return true
    }

    /** The now-programme of the live channel, when it can be watched from its start (Xtream catch-up). */
    private var fromStart: com.fahadali.lumora.data.xtream.EpgEntry? = null
    /** Watching a programme from its start: the live channel to go back to. */
    private var liveReturn: Intent? = null

    private fun canStartOver(ch: ChannelEntity, show: com.fahadali.lumora.data.xtream.EpgEntry?): Boolean =
        show != null && (xtream != null || ch.streamId == null) && com.fahadali.lumora.data.epg.CatchUp.possible(ch, show.startMs, System.currentTimeMillis()) &&
            System.currentTimeMillis() - show.startMs > FROM_START_AFTER_MS

    /** The live programme from its beginning (the provider's catch-up), with a way back to live. */
    private fun playFromStart() {
        val ch = current ?: return
        val show = fromStart ?: return
        lifecycleScope.launch {
            val playlist = repo.getPlaylist(owner(ch)) ?: return@launch
            val url = com.fahadali.lumora.data.epg.CatchUp.url(ch, playlist, xtream, show.startMs, show.endMs, System.currentTimeMillis()) ?: return@launch
            liveReturn = intent
            val catchUp = queueIntent(
                this@PlayerActivity, owner(ch),
                listOf(QueueItem(show.title, getString(R.string.from_start_subtitle, ch.name), url, ch.logo, null)), 0,
            )
            setIntent(catchUp)
            load(catchUp)
        }
    }

    private fun backToLive() {
        val live = liveReturn ?: return
        liveReturn = null
        setIntent(live)
        load(live)
    }

    /** The channel before this one, for "Last channel" (a TV remote's back/recall button). */
    private var previousIndex = -1

    private fun jumpTo(newIndex: Int) {
        if (newIndex == index || newIndex !in channels.indices) return
        val rescue = rescuing
        // The user's own switch: every feed may be tried again by a later rescue.
        if (!rescuing) rescueTried.clear()
        rescuing = false
        saveProgress()
        creditsWatchedFor = null
        previousIndex = index
        index = newIndex
        // The intent follows the channel (R3-06): Start over keeps this intent to come back to, and
        // Back to live played the channel the player was opened on (A -> B, Start over, Back to live
        // gave A). A restore comes back to it too. A rescue's other feed is the same channel.
        if (!queueMode && !rescue) current?.let { intent.putExtra(EXTRA_CHANNEL_ID, it.id).putExtra(EXTRA_START_INDEX, index) }
        play()
        // Zapped with the list up (a remote's channel keys): its mark follows.
        if (::drawer.isInitialized && drawer.isOpen) drawer.setList(channels, index, zapKey)
        binding.root.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        // The loading cover already names it.
        if (coverFor == null) showBanner(zapBanner())
    }

    /**
     * Media3 puts subtitles inside the video frame, so a zoomed / cropped picture (bigger than the
     * screen, e.g. on the unfolded display) carried them off-screen. Keep them on the player's own
     * full-size layer instead, always laid out against what's actually visible.
     */
    /** Anime's styled subtitles in their own look; the plain ones step aside for it. */
    private val ownLook by lazy { OwnLook(this) { wearLook() } }

    private fun wearLook() {
        ownLook.wear()
        binding.playerView.subtitleView?.isInvisible = ownLook.shows
        subtitleDock.ownLook = if (ownLook.there) ownLook.wanted else null
    }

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

    private fun applyAspect() {
        val parent = binding.playerView.parent as android.view.View
        AspectMode.from(resizeModeIndex).apply(binding.playerView, parent.width, parent.height)
    }

    /** The user chose a shape this session (button, pinch, two-finger swipe): a fold keeps it. */
    private var aspectTouched = false

    /**
     * The shape a screen starts in. The saved default (e.g. 4:3) suits the near-square unfolded
     * screen; the folded phone is wide, so it is always Fit there.
     */
    private fun defaultAspectIndex(config: Configuration) =
        if (config.smallestScreenWidthDp >= 600) settings.defaultAspect.coerceIn(0, AspectMode.entries.lastIndex)
        else AspectMode.FIT.ordinal

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Folded / unfolded mid-film: the other screen's own shape (it kept the first screen's),
        // unless the user picked one.
        val wanted = defaultAspectIndex(newConfig)
        if (!aspectTouched && wanted != resizeModeIndex) {
            resizeModeIndex = wanted
            binding.root.post { applyAspect() }
        }
        // The action row takes its slots for the new width (6 or 4, then More); the overlay's insets
        // and label fitting follow by themselves.
        updateActions()
    }

    /**
     * Subtitles are sized against the whole player (they're lifted out of the picture), so on the
     * near-square unfolded screen, where a film's picture is far shorter than the screen, they came
     * out bigger than folded. Scaled by the picture's height instead, but never below 75% of the
     * screen-sized text, so a letterboxed film's lines stay readable.
     */
    private fun updateSubtitleScale() {
        val viewH = binding.playerView.height
        if (viewH <= 0) return
        val frame = binding.playerView.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_content_frame)
        val picH = frame?.height?.takeIf { it > 0 }?.coerceAtMost(viewH) ?: viewH
        subtitles.pictureScale = maxOf(picH.toFloat(), 0.75f * viewH) / viewH
    }

    /** The controls are up (or going): where [placeOverlays] puts the banner and level pill. */
    private var overlaysForControls = false

    /**
     * Out of the controls' way while they're up: the banner above the seek bar and pills (it sat on
     * them) and the level pill under the top bar. Back where they were when the controls go.
     */
    private fun placeOverlays() {
        val dp = resources.displayMetrics.density
        val up = overlaysForControls && controlsShown
        // The notice lifts on the overlay's spatial spring.
        notice.liftPx = if (up) (bottomAreaHeight() + 12 * dp - BANNER_MARGIN_DP * dp).coerceAtLeast(0f) else 0f
        // The pill (Skip intro / Start over) lifts itself over the seek row in the overlay.
        placeSaidCard()
        placeUpNext()
        // Post-play: out of their way while they're up (back when they go).
        if (postPlayCard?.showing == true && !placePostPlay()) hidePostPlay()
    }

    /**
     * What the controls take at the bottom (the overlay's seek row and actions), with the last lines
     * said over them when they're up: what the banner, the cards and the level pill keep clear of.
     */
    private fun bottomAreaHeight(): Int {
        // Beside the centre row (held sideways) it is in nobody's way.
        val beside = resources.configuration.let { PlayerOverlaysState.saidBesideDp(it.screenWidthDp, it.screenHeightDp) } > 0
        val said = overlays.saidHeightPx.takeIf { it > 0 && !beside && overlays.said.isNotEmpty() }
            ?.let { it + (SAID_GAP_DP * resources.displayMetrics.density).toInt() } ?: 0
        return controlsUi.bottomAreaPx + said
    }

    /** The last lines said sit just above the controls' seek row. */
    private fun placeSaidCard() {
        overlays.saidBottomPx = controlsUi.bottomAreaPx + (SAID_GAP_DP * resources.displayMetrics.density).toInt()
    }

    /** What's known of a queued episode beyond its name (R2-08, P58): its length, air date and synopsis. */
    private data class EpisodeFact(val minutes: Int?, val airedMs: Long?, val synopsis: String?)

    /** The queue's episodes' facts by url, for [episodeFactsFor] (its show); asked once. */
    private val episodeFacts = HashMap<String, EpisodeFact>()
    private var episodeFactsFor: String? = null
    private var episodeFactsJob: Job? = null
    /** The show's backdrop: Hide spoilers' stand-in for an unseen still before Android 12. */
    private var episodeShowArt: String? = null
    /** Redraws the Episodes panel on screen in place (facts in, a tick changed); null: none up. */
    private var refreshEpisodes: (() -> Unit)? = null
    /** "Choose source" was picked for this episode: it starts with the Sources panel, no automatic pick. */
    private var chooseSourceFor: String? = null

    /**
     * The queue's episodes, a season at a time (the one playing first; chips for the others), each
     * with its still and how much of it has been seen, and (R2-08, P58) "42 min · 12 Oct" and a
     * two-line synopsis that fade in from the show's meta (the copy kept will do) or the Xtream
     * series info: the panel opens at once and never waits for them. With Hide spoilers, an unseen
     * episode's still is blurred (Android 12+; before that the show's backdrop stands in) and its
     * synopsis kept back. A long-press: Play, Choose source, Mark watched / unwatched.
     */
    private fun showEpisodes(season: Int = -1) {
        // Queue items say "Show · Season 2" under the title.
        val seasonOf = channels.map { it.groupTitle?.substringAfterLast(" · ", "").orEmpty() }
        // A random queue is still listed as the show runs.
        val seasons = seasonOf.distinct().let { s -> if (shuffled) s.sortedBy(com.fahadali.lumora.data.EpisodeOrder::numberIn) else s }
        val shown = seasons.getOrNull(season) ?: seasonOf.getOrNull(index) ?: return
        val picks = channels.indices.filter { seasonOf[it] == shown }
            .let { p -> if (shuffled) p.sortedBy { com.fahadali.lumora.data.EpisodeOrder.numberIn(channels[it].name) } else p }
        val owner = current?.let(::owner) ?: playlistId.coerceAtLeast(0)
        val queue = channels
        lifecycleScope.launch {
            val progress = repo.progressFor(owner, picks.map { queue[it].url })
            if (isFinishing) return@launch
            // The queue grew meanwhile (a resumed episode's season came in): its own rows.
            if (channels !== queue) {
                showEpisodes(season)
                return@launch
            }
            loadEpisodeFacts()
            fun rows(): List<PlayerSheet.Episode> {
                val seen = app.watchedFor(owner)
                val hide = settings.hideSpoilers
                val factsPending = episodeFactsJob?.isActive == true
                return picks.map { i ->
                    val ch = queue[i]
                    val p = progress[ch.url]
                    val watched = seen.isWatched(ch.url)
                    val fraction = p?.takeIf { it.durationMs > 0 }?.let { it.positionMs.toFloat() / it.durationMs }?.coerceIn(0f, 1f) ?: 0f
                    val left = p?.let { ((it.durationMs - it.positionMs) / 60_000L).toInt() } ?: 0
                    val fact = episodeFacts[ch.url]
                    // Not seen, not started, not the one on: Hide spoilers keeps it to itself.
                    val secret = hide && !watched && fraction <= 0.01f && i != index
                    val blur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    PlayerSheet.Episode(
                        title = EPISODE_NAME.find(ch.name)?.let { m ->
                            val n = m.groupValues[1].toIntOrNull()
                            if (n == null) ch.name else "${getString(R.string.episode_number, n)} · ${m.groupValues[2]}"
                        } ?: ch.name,
                        detail = episodeDetail(watched, fraction, left, fact),
                        // Before Android 12 there's no blur: the show's own picture instead (never the still).
                        image = if (secret && !blur) episodeShowArt ?: showPoster(queueItems.getOrNull(i)?.detailsChannelId) else ch.logo,
                        progress = fraction,
                        watched = watched,
                        synopsis = fact?.synopsis,
                        secret = secret,
                        pending = fact == null && factsPending,
                    )
                }
            }
            val list = sheet.episodes(
                getString(R.string.episodes), rows(), picks.indexOf(index),
                filters = seasons.takeIf { it.size > 1 }, filter = seasons.indexOf(shown),
                onFilter = { f -> showEpisodes(f) },
                longActions = { i -> picks.getOrNull(i)?.let { episodeActions(it) }.orEmpty() },
            ) { i ->
                val pick = picks[i]
                if (pick != index) zap(pick - index)
            }
            refreshEpisodes = { if (list.isShowing && channels === queue) list.update(rows()) }
        }
    }

    /** "Watched · 42 min · 12 Oct", "12 min left · 12 Oct", "42 min · 12 Oct" (what's known of it). */
    private fun episodeDetail(watched: Boolean, fraction: Float, left: Int, fact: EpisodeFact?): String? {
        val parts = ArrayList<String>(3)
        val partly = !watched && fraction > 0.01f && left > 0
        if (watched) parts += getString(R.string.watched)
        if (partly) parts += getString(R.string.minutes_left, left)
        else fact?.minutes?.let { parts += runtimeText(it) }
        fact?.airedMs?.let { parts += dayText(it) }
        return parts.joinToString(" · ").ifEmpty { null }
    }

    /** "42 min", "1 h 5 min". */
    private fun runtimeText(minutes: Int): String =
        if (minutes >= 60) getString(R.string.r2p_hours_minutes, minutes / 60, minutes % 60) else getString(R.string.r2p_minutes, minutes)

    /** "12 Oct" this year, "12 Oct 2019" another (the phone's own date order). */
    private fun dayText(ms: Long): String {
        val year = java.util.Calendar.getInstance()
        val thisYear = year.get(java.util.Calendar.YEAR)
        year.timeInMillis = ms
        val flags = android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH or
            if (year.get(java.util.Calendar.YEAR) == thisYear) android.text.format.DateUtils.FORMAT_NO_YEAR else android.text.format.DateUtils.FORMAT_SHOW_YEAR
        return android.text.format.DateUtils.formatDateTime(this, ms, flags)
    }

    /**
     * The facts of the queue's episodes, once per show, in the background: the show's meta (the
     * copy kept will do: lengths, dates and synopses don't change) or the Xtream series info.
     * True while they're on their way (the rows keep their synopsis lines meanwhile).
     */
    private fun loadEpisodeFacts(): Boolean {
        val ch = current ?: return false
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        val key = Stremio.parseKey(ch.url)
        val detailsId = item?.detailsChannelId
        val show = when {
            key != null && key.first == Stremio.TYPE_SERIES -> "stremio:${detailsId ?: Stremio.showIdOf(key.second)}"
            key == null && detailsId != null && xtream != null -> "xtream:$detailsId"
            else -> return false
        }
        if (episodeFactsFor == show) return episodeFactsJob?.isActive == true
        episodeFactsFor = show
        episodeFacts.clear()
        episodeShowArt = null
        episodeFactsJob?.cancel()
        episodeFactsJob = lifecycleScope.launch {
            val found: Map<String, EpisodeFact>? = try {
                if (key != null) stremioFacts(ch, key.second) else xtreamFacts(detailsId!!)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (episodeFactsFor != show) return@launch
            // Nothing found (offline, no meta): asked again the next time the panel opens.
            if (found == null) episodeFactsFor = null else episodeFacts.putAll(found)
            // Done before the redraw: rows() reads "pending" from this job, which is still
            // active while its own body runs, so rows the facts didn't fill kept a blank gap.
            if (episodeFactsJob === coroutineContext[Job]) episodeFactsJob = null
            refreshEpisodes?.invoke()
        }
        return true
    }

    private suspend fun stremioFacts(ch: ChannelEntity, episodeId: String): Map<String, EpisodeFact>? {
        val meta = stremioRepo.meta(Stremio.TYPE_SERIES, seriesIdOf(ch, episodeId), saved = true) ?: return null
        episodeShowArt = meta.preview.background?.takeIf { it.isNotBlank() } ?: meta.preview.poster
        return meta.videos.associate { v ->
            Stremio.key(Stremio.TYPE_SERIES, v.id) to EpisodeFact(
                EpisodeFacts.runtime(v.runtime, meta.runtime, v.season),
                com.fahadali.lumora.data.AirDates.parse(v.released),
                v.overview?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    }

    private suspend fun xtreamFacts(detailsId: Long): Map<String, EpisodeFact>? {
        val client = xtream ?: return null
        val row = repo.getChannel(detailsId)?.takeIf { it.kind == Kind.SERIES } ?: return null
        val info = xtreamSeriesInfo(row.streamId ?: return null) ?: return null
        episodeShowArt = info.backdrop?.takeIf { it.isNotBlank() } ?: info.poster ?: row.logo
        return info.episodes.values.flatten().associate { e ->
            client.episodeUrl(e.id, e.containerExt) to EpisodeFact(
                e.durationSecs?.let { (it / 60).toInt() }?.takeIf { it > 0 },
                e.airDate,
                e.plot?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    }

    /**
     * An episode's long-press in the panel (an M3 menu at the row): Play, Choose source (Stremio: it
     * starts with the Sources panel instead of an automatic pick), Mark watched / unwatched (the
     * row's tick follows in place).
     */
    private fun episodeActions(at: Int): List<Pair<CharSequence, () -> Unit>> {
        val ch = channels.getOrNull(at) ?: return emptyList()
        val ticks = app.watchedFor(owner(ch))
        val seen = ticks.isWatched(ch.url)
        return buildList<Pair<Int, () -> Unit>> {
            add(R.string.play to {
                sheet.close()
                if (at != index) zap(at - index)
            })
            if (Stremio.parseKey(ch.url) != null) add(R.string.r2p_choose_source to {
                sheet.close()
                chooseSource(at)
            })
            add((if (seen) R.string.mark_unwatched else R.string.mark_watched) to {
                ticks.set(ch.url, !seen)
                refreshEpisodes?.invoke()
            })
        }.map { (label, run) -> getString(label) to run }
    }

    /** Queue item [at] with the Sources panel open instead of an automatic pick (the one on: the panel now). */
    private fun chooseSource(at: Int) {
        val ch = channels.getOrNull(at) ?: return
        if (at == index && sourceSetFor == ch.url && coverFor == null) {
            showSources()
            return
        }
        chooseSourceFor = ch.url
        if (at == index) play() else zap(at - index)
    }

    /**
     * The centre row's side buttons (R1-03, P54). Anything with a timeline (films, episodes,
     * catch-up): back / forward by the seek step, written in them (Settings > Playback, read again
     * whenever the controls show), dimmed and off until the length is known. Live channel lists:
     * previous / next channel, as before (a list is a ring, never dimmed). A queue's next episode and
     * its episodes are labelled buttons in the action row instead ([updateActions]): here, one stray
     * tap started another episode, and TalkBack called it "channel". It runs on every progress tick:
     * plain state writes, nothing recomposes unless something changed.
     */
    private fun updateQueueButtons() {
        val seeks = !isLive()
        controlsUi.centreSeeks = seeks
        controlsUi.stepSeconds = (settings.seekStepMs / 1000).toInt()
        controlsUi.stepMs = settings.seekStepMs.toLong()
        controlsUi.sidesShown = seeks || channels.size > 1
        // Still loading (no length yet): a seek from here restarted the film.
        controlsUi.sidesEnabled = !seeks || hasTimeline()
    }

    private fun expandSeason(seriesChannelId: Long, current: QueueItem) = lifecycleScope.launch {
        if (current.url.startsWith("stremio:")) {
            expandStremioSeason(seriesChannelId, current)
            return@launch
        }
        // A downloaded IPTV episode plays alone, offline (W6-POLISH; QueuePlay.mayGrowOnline).
        if (!QueuePlay.mayGrowOnline(queueMode, current.url, pickedStreams[current.url])) return@launch
        val client = xtream ?: return@launch
        val series = repo.getChannel(seriesChannelId)?.takeIf { it.kind == Kind.SERIES && it.streamId != null } ?: return@launch
        pageKinds[series.id] = Kind.SERIES
        // The same answer as the loading cover's and the Episodes panel's (one request per show).
        val info = xtreamSeriesInfo(series.streamId!!) ?: return@launch
        val ep = info.episodes.values.flatten().firstOrNull { client.episodeUrl(it.id, it.containerExt) == current.url } ?: return@launch
        // The whole show, so autoplay carries on into the next season (EpisodeOrder).
        val show = com.fahadali.lumora.data.EpisodeOrder.whole(info.episodes, ep.season) { it.number }
        if (show.size < 2 || !queueMode || queueItems.size != 1 || queueItems[0].url != current.url) return@launch
        val items = show.map {
            QueueItem(
                title = getString(R.string.episode_n_title, it.number, it.title),
                subtitle = "${series.name} · ${getString(R.string.season_n, it.season)}",
                url = client.episodeUrl(it.id, it.containerExt),
                poster = it.image ?: series.logo,
                detailsChannelId = series.id,
            )
        }
        val at = items.indexOfFirst { it.url == current.url }.takeIf { it >= 0 } ?: return@launch
        queueItems = items
        channels = items.mapIndexed { i, q ->
            ChannelEntity(
                id = -(i + 1L), playlistId = playlistId, position = i, name = q.title,
                groupTitle = q.subtitle, url = q.url, kind = Kind.MOVIE, logo = q.poster,
            )
        }
        index = at
        updateQueueButtons()
    }

    /** Stremio episode resumed on its own: queue the rest of the show from the addon's meta. */
    private suspend fun expandStremioSeason(seriesChannelId: Long, current: QueueItem) {
        val (_, seriesId) = repo.getChannel(seriesChannelId)?.url?.let { Stremio.parseKey(it) } ?: return
        val (_, videoId) = Stremio.parseKey(current.url) ?: return
        val meta = stremioRepo.meta(Stremio.TYPE_SERIES, seriesId) ?: return
        val v = meta.videos.firstOrNull { it.id == videoId } ?: return
        // The whole show, so autoplay carries on into the next season (EpisodeOrder), without what
        // hasn't aired yet (R1-03, P52): Next, its preload, autoplay and Up next only ever see
        // episodes that are out. The one playing stays, whatever its date says.
        val whole = com.fahadali.lumora.data.EpisodeOrder.whole(meta.videos.groupBy { it.season }, v.season) { it.episode }
        val show = com.fahadali.lumora.data.EpisodeOrder.aired(whole, v) { com.fahadali.lumora.data.AirDates.parse(it.released) }
        if (!queueMode || queueItems.size != 1 || queueItems[0].url != current.url) return
        // The first one still to come: said when the last one out ends ("S38 E4 comes out Mon 26 Oct").
        nextAiring = whole.drop(whole.indexOf(v).takeIf { it >= 0 }?.plus(1) ?: whole.size).firstNotNullOfOrNull { e ->
            com.fahadali.lumora.data.AirDates.parse(e.released)
                ?.takeIf { com.fahadali.lumora.data.AirDates.upcoming(it) }
                ?.let { NextAiring(e.season, e.episode, it) }
        }
        if (show.size < 2) return
        val items = show.map {
            QueueItem(
                title = getString(R.string.episode_n_title, it.episode, it.title),
                subtitle = "${meta.preview.name} · ${getString(R.string.season_n, it.season)}",
                url = Stremio.key(Stremio.TYPE_SERIES, it.id),
                poster = it.thumbnail ?: meta.preview.poster,
                detailsChannelId = seriesChannelId,
            )
        }
        val at = items.indexOfFirst { it.url == current.url }.takeIf { it >= 0 } ?: return
        val playing = channels.getOrNull(index) ?: return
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

    private fun zap(delta: Int) {
        if (channels.size < 2) return
        if (!queueMode) {
            // A channel list is a ring: past the last one is the first.
            jumpTo((index + delta).mod(channels.size))
            return
        }
        // An episode queue has ends. Previous on S1E1 used to jump to the finale, and Next on the
        // finale restarted the show.
        val next = index + delta
        if (next !in channels.indices) return
        saveProgress()
        creditsWatchedFor = null
        index = next
        play()
        if (coverFor == null) showBanner(zapBanner())
    }

    /** Xtream short EPG: "Now: … · Next: …" under the channel name. */
    private fun loadNowNext(channel: ChannelEntity) {
        val client = xtream ?: return
        val streamId = channel.streamId ?: return
        epgJob = lifecycleScope.launch {
            val entries = runCatching { client.shortEpg(streamId, 3) }.getOrNull().orEmpty()
            if (current !== channel) return@launch
            val now = System.currentTimeMillis()
            val nowShow = entries.firstOrNull { now in it.startMs until it.endMs }
            val nextShow = entries.firstOrNull { it.startMs >= (nowShow?.endMs ?: now) }
            val parts = listOfNotNull(
                nowShow?.let { getString(R.string.now_next, it.title) },
                nextShow?.let { getString(R.string.next_prefix, it.title) },
            )
            if (parts.isNotEmpty()) controlsUi.subtitle = parts.joinToString("  ·  ")
            // The live row's programme bar: its start, its end and how far in it is.
            controlsUi.programme = nowShow?.takeIf { it.endMs > it.startMs }?.let {
                PlayerControlsState.Programme(it.startMs, it.endMs, clock(it.startMs), clock(it.endMs))
            }
            updateProgramme()
            // Started a while ago and the provider keeps it: a "From the start" pill.
            fromStart = nowShow?.takeIf { canStartOver(channel, it) }
            actionsKey = null
            updateActions()
        }
    }

    /** What ran here, for "Your year"; an addon's error clip is no film. */
    private val tallyClock by lazy { repo.tallyClock { current?.takeIf { !playingErrorClip() }?.let { owner(it) to isLive() } } }

    /**
     * Whose resume point and tick an item is: its playlist / Stremio profile (each keeps its own),
     * else the one this player was opened for. 0: not known.
     */
    private fun owner(ch: ChannelEntity): Long = ch.playlistId.takeIf { it > 0 } ?: playlistId.coerceAtLeast(0)

    /** What a resume point of [ch] shows in Continue watching (its card, and what a tap opens). */
    private fun progressMeta(ch: ChannelEntity, pos: Long, dur: Long): WatchProgressEntity {
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        return WatchProgressEntity(
            url = ch.url, positionMs = pos, durationMs = dur,
            playlistId = owner(ch),
            title = item?.title ?: ch.name,
            subtitle = item?.subtitle ?: ch.groupTitle,
            poster = item?.poster ?: ch.logo,
            detailsChannelId = item?.detailsChannelId,
        )
    }

    /** The audio track playing now, if known. */
    private fun selectedAudio(): androidx.media3.common.Format? = player.currentTracks.groups
        .filter { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
        .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let(g::getTrackFormat) }

    /** "EN" for English (null: not said, or undetermined). */
    private fun shortLanguage(lang: String?): String? =
        lang?.takeIf { it.isNotBlank() && it != "und" && it != C.LANGUAGE_UNDETERMINED }?.substringBefore('-')?.take(3)?.uppercase()

    /** Surround only ("5.1", "7.1"): stereo is what everything is. */
    private fun channelLayout(channels: Int): String? = PlayerRules.channelLayout(channels)

    private fun speedText(speed: Float): String =
        (if (speed % 1f == 0f) speed.toInt().toString() else "%.2f".format(java.util.Locale.ROOT, speed).trimEnd('0')) + "\u00D7"

    /** The subtitle track showing now, if any. */
    private fun selectedText(): androidx.media3.common.Format? = player.currentTracks.groups
        .filter { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
        .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let(g::getTrackFormat) }

    /** The subtitles showing, when they're a WebVTT file on the web (what a TV can fetch and show). */
    private fun castableSubtitles(): androidx.media3.common.MediaItem.SubtitleConfiguration? {
        val id = selectedText()?.id ?: return null
        val configs = subtitles.configs()
        return configs.firstOrNull { it.id != null && id.contains(it.id!!) }?.takeIf {
            it.mimeType == androidx.media3.common.MimeTypes.TEXT_VTT && (it.uri.scheme == "http" || it.uri.scheme == "https")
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
        if (!::player.isInitialized || liveScrub.active || !player.isPlaying || dozing) return
        val ch = current ?: return
        if (ch.kind == Kind.LIVE || player.isCurrentMediaItemLive || sourceSetFor != ch.url) return
        if ((coverFor != null && !coverMedia) || playingErrorClip()) return
        if (!com.fahadali.lumora.ui.local.LocalVideos.keeps(this, ch.url)) return
        val dur = player.duration
        val pos = player.currentPosition
        if (dur == C.TIME_UNSET || !PlayerRules.keepsPlace(pos, dur, knownCredits(dur)?.startMs)) return
        val meta = progressMeta(ch, pos, dur)
        keeping = app.appScope.launch { repo.saveProgress(owner(ch), ch.url, pos, dur, meta, push = false) }
    }

    /**
     * Saves where the item is, on the app's scope (this often runs while the activity finishes).
     * The save: null when nothing was saved. A doze's un-tick waits for the saves still running
     * ([inFlightSaves], R1-03), so it always lands last.
     */
    private fun saveProgress(): Job? {
        if (!::player.isInitialized) return null
        // This one has the last word.
        keeping?.cancel()
        val ch = current ?: return null
        if (ch.kind == Kind.LIVE || player.isCurrentMediaItemLive) return null
        // Loading cover up, this item's stream not set yet: the player still holds the previous one's position.
        if (coverFor != null && !coverMedia) return null
        // A dead source's error clip: its few seconds are not where the film is.
        if (playingErrorClip()) return null
        // Another app's file, lent for this once: it couldn't be opened from Continue watching.
        if (!com.fahadali.lumora.ui.local.LocalVideos.keeps(this, ch.url)) return null
        val dur = player.duration
        if (dur == C.TIME_UNSET) return null
        // A doze being put away (goodnight, the end of the queue, "Still watching?" unanswered): the
        // episodes that played on untouched are unwatched again (rememberDoze), so this save and
        // onPause / onStop's after finish() keep the plain position as left untouched (R3-06: under
        // 90%, PlayerRules.DOZE_SAVE_CAP): no tick, no credits, no Up next, no "finished" to Trakt.
        val pos = PlayerRules.savedPosition(placeNow(), dur, dozing)
        val meta = progressMeta(ch, pos, dur)
        // Finished: the last 5%, or at / past its credits when they're known (R1-03). Leaving at an
        // anime's ending (~93% in) by Next or Play now left it unticked, with a resume point and no
        // Up next.
        val credits = if (dozing) null else knownCredits(dur)
        val atCredits = credits != null && pos >= credits.startMs && pos <= dur * 0.95
        // Finished an episode with another one queued after it: that one becomes "Up next".
        val next = if (queueMode && !shuffled && (pos > dur * 0.95 || atCredits)) queueItems.getOrNull(index + 1) else null
        // App scope: this often runs while the activity is finishing.
        val save = app.appScope.launch {
            // At the credits: saved as played to its end, so the repository ticks it, forgets its
            // resume point and tells Stremio / Trakt, exactly as it does for the last 5%.
            if (atCredits) repo.saveProgress(owner(ch), ch.url, dur, dur, meta)
            else repo.saveProgress(owner(ch), ch.url, pos, dur, meta)
            if (next != null && next.detailsChannelId != null) {
                repo.saveUpNext(
                    WatchProgressEntity(
                        url = next.url, positionMs = 0, durationMs = 0,
                        playlistId = owner(ch),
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

    /** Saves started here and maybe still running (the doze's un-tick goes after them). Main thread only. */
    private val inFlightSaves = ArrayList<Job>()

    /**
     * Pause ⇄ play on the centre button and the deck: what the user asked for (playWhenReady). The
     * overlay morphs the glyph and the button's shape on the motion scheme's springs.
     */
    private fun setPlayIcon(playing: Boolean) {
        controlsUi.playing = playing
    }

    private val playerListener = object : Player.Listener {
        // Catch-up kit: what the player shows (subtitles on), for the pause card and Bedtime.
        override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
            val said = cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n")
            transcript.onCues(player.currentPosition, said)
            secondSubs?.over(said, cueGroup.cues.isNotEmpty())
            // After the player's own view has them.
            if (dockUp) handler.post { if (dockUp) dockSample() }
        }

        override fun onPlaybackStateChanged(state: Int) {
            // An addon's error clip instead of the film: never saved, ticked or rolled on from; the
            // next source starts where this one was meant to.
            if ((state == Player.STATE_READY || state == Player.STATE_ENDED) && playingErrorClip()) {
                skipErrorClip()
                return
            }
            // A finger looks through the film: its waits and its end mean nothing until it lifts.
            if (liveScrub.active) return
            // Loading cover: this item's stream is ready (fill completes, fade), or ended before it was.
            // Before the autoplay below, which may put up the next episode's cover.
            if (coverMedia && state == Player.STATE_READY) hideLoadingCover(fade = true)
            if (coverMedia && state == Player.STATE_ENDED) hideLoadingCover(fade = false)
            updatePipParams()
            if (state == Player.STATE_READY) firstFrameShown = true // audio-only streams never render a frame
            // What's really playing, now that its formats are known (P61); "Start over" once it's on (P62).
            if (state == Player.STATE_READY) {
                refreshStreamBadges()
                if (resumeOffer != null) skipTick()
            }
            if (state == Player.STATE_READY) maybeAutoSubtitles()
            // Another channel, or live again: the badge follows.
            if (state == Player.STATE_READY) sayBehind()
            if (state == Player.STATE_READY && recapFor != null) scheduleRecapEnd()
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
            if (state == Player.STATE_READY) { handler.removeCallbacks(forgetTried); handler.postDelayed(forgetTried, GOOD_PLAY_MS) }
            // Its intro / recap / credits, in the background (never in the way of the start).
            if (state == Player.STATE_READY) loadSkips()
            // This item plays: the next one's cover art into the cache now, not when its cover opens.
            if (state == Player.STATE_READY && queueMode && coverFor == null) warmNextCover()
            setSpinner(state == Player.STATE_BUFFERING ||
                (!firstFrameShown && state == Player.STATE_IDLE && !errorShown))
            // Torrent still filling in: say how it's going while we wait.
            handler.removeCallbacks(torrentTick)
            if (state == Player.STATE_BUFFERING && pickedStreams[current?.url]?.torrent == true) handler.post(torrentTick)
            // Spinner and play button share the centre: never show both.
            controlsUi.playVisible = state != Player.STATE_BUFFERING
            if (state == Player.STATE_READY) {
                retries = 0
                clipSkips = null // a real stream: error clips count from 0 again
            }
            // Episodes: roll on to the next one.
            if (state == Player.STATE_ENDED && !isLive()) current?.let { app.watchedFor(owner(it)).set(it.url, true) }
            if (state == Player.STATE_ENDED && queueMode) {
                current?.let { ch -> lifecycleScope.launch { repo.saveProgress(owner(ch), ch.url, 0, 0) } }
                // Bedtime, "Still watching?", the next one or the end (the same as the credits' countdown).
                rollOn(ended = true)
            }
            updateProgress()
        }

        override fun onRenderedFirstFrame() {
            firstFrameShown = true
            sayAge()
            showBuffering(false)
            overlays.audio = null
            refreshStreamBadges()
            // "Resumed at 42:10 · Start over" with the picture, not up to a second later (P62).
            if (resumeOffer != null) skipTick()
        }

        // A seek by the user (the bar, a double-tap, a remote, Skip intro): the start point is
        // theirs now, "Start over" has done its job (P62). The start's own position isn't a seek.
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && firstFrameShown && resumeOffer != null) endResumeOffer()
            // "What was that?": a seek of the user's own, outside what it went back over, ends it.
            if (reason == Player.DISCONTINUITY_REASON_SEEK && wwt.active && !liveScrub.active) onWhatWasThatAction(wwt.onSeek(newPosition.positionMs))
        }

        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) = updateActions()

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            // The actions say what's on (audio language, subtitles, quality choice).
            tracksVersion++
            updateActions()
            if (dockUp) fillDock()
            dockFill?.invoke()
            // Sound but no picture (radio, audio-only files): artwork instead of a black screen.
            val groups = tracks.groups
            if (groups.isEmpty()) return
            enforceAudioLanguage(tracks)
            refreshStreamBadges()
            val video = groups.any { it.type == C.TRACK_TYPE_VIDEO }
            val audio = groups.any { it.type == C.TRACK_TYPE_AUDIO }
            val ch = current
            if (!video && audio && ch != null) {
                if (overlays.audio?.name != ch.name || overlays.audio?.art != ch.logo) {
                    overlays.audio = PlayerOverlaysState.AudioOnly(ch.name, ch.logo?.takeIf { it.isNotBlank() })
                }
                overlays.audioPlaying = player.isPlaying
            } else overlays.audio = null
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying && controlsShown) scheduleHide()
            overlays.audioPlaying = isPlaying
            updatePipParams()
        }

        // The button shows what the user asked for (play / pause), not isPlaying: that flips off
        // and on during every buffering stall and restarted the morph half way (the glitch).
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            holdLive(paused = !playWhenReady)
            setPlayIcon(playWhenReady)
            // Auto-enter follows playWhenReady + state, so both have to refresh the params.
            updatePipParams()
            if (playWhenReady) stopCastingForLocalPlay()
            updateSaidCard()
            if (tabletop) deck.setPlaying(playWhenReady)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            updatePipParams()
            applyHdrMode()
            refreshStreamBadges()
            binding.playerView.post { updateSubtitleScale() }
        }

        override fun onPlayerError(error: PlaybackException) {
            when {
                error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                    // Live from here on: nothing is kept any more, and the badge says so.
                    liveHold.toLive()
                    controlsUi.behindLive = null
                    player.seekToDefaultPosition()
                    player.prepare()
                }
                // A Stremio link the server refuses or no longer has (debrid links expire): asking the
                // same url three more times never helped. The next best source, at once, and it says so.
                isStremio && httpCodeOf(error) in EXPIRED_CODES && current?.let { pickedStreams[it.url] } != null -> {
                    val ch = current!!
                    pickedStreams.remove(ch.url)?.let { markDead(ch, it) }
                    lastErrorCode = error.errorCodeName
                    expiredFor = ch.url
                    pendingSeekMs = player.currentPosition.takeIf { it > 0 && !isLive() }
                    play()
                }
                // Extension-less HLS URLs (common with tokens) get sniffed as progressive and fail.
                !triedHlsFallback && error.errorCode in HLS_FALLBACK_ERRORS -> {
                    triedHlsFallback = true
                    play(forceHls = true)
                }
                retries < MAX_RETRIES -> {
                    retries++
                    showStatus(getString(R.string.reconnecting), busy = true)
                    // Not if another title (or source) is loading by then: it would restart this one behind its cover.
                    val ch = current
                    handler.postDelayed({ if (current === ch && (coverFor == null || coverMedia)) player.prepare() }, 1500L * retries)
                }
                // Live and out of retries: another feed of it, if there is one (LiveRescue).
                rescueLive() -> Unit
                else -> {
                    showBuffering(false)
                    lastErrorCode = error.errorCodeName
                    errorText = errorWords(error)
                    setErrorShown(true, if (isStremio) null else otherAction())
                    hideLoadingCover(fade = false)
                    // Stremio: a dead link (expired debrid URL etc.): forget it (here, next time and in
                    // every automatic pick this session) and offer the others.
                    current?.takeIf { isStremio }?.let { ch ->
                        pickedStreams.remove(ch.url)?.let { markDead(ch, it) }
                        showSources()
                    }
                }
            }
        }
    }

    // ── Controls ────────────────────────────────────────────────────────────────

    private fun setupControls() {
        // M3E (wave 1): ONE Compose overlay in the title's dark scheme; this activity writes its
        // state ([controlsUi]) and answers its controls ([controlsListener]).
        binding.controls.setPlayerControls(controlsUi, controlsListener, notice, overlays, overlaysListener, deckSlot)
        // The last lines said changed height: the notice and the cards keep clear of them.
        overlays.onSaidMeasured = { binding.root.post { if (!isFinishing) placeOverlays() } }
        // The length, or the time left (R2-08, P60): a tap switches, and it's remembered.
        timeLeft = settings.prefs.getBoolean(KEY_TIME_LEFT, false)
        controlsUi.timeLeft = timeLeft
        // The banner, the level pill, the cards and the last lines said keep clear of the bars:
        // placed again when the bars' sizes change (after their layout, never inside it).
        controlsUi.onBarsMeasured = { binding.root.post { if (!isFinishing) placeOverlays() } }
    }

    /** What the overlays' own controls do (the said card, the recap, "Still watching?", tonight's limit). */
    private val overlaysListener = object : PlayerOverlaysListener {
        override fun onSaidLine(line: PlayerOverlaysState.SaidLine) = playSaidLine(line)
        override fun onRecapPlay() = recapPlay()
        override fun onRecapReplay() = recapReplay()
        override fun onStillWatchingContinue() = stillWatchingContinue()
        override fun onStillWatchingStop() = stillWatchingStop()
        override fun onTonightClose() = finish()
        override fun onTonightWatch() = tonightWatch()
    }

    /** What the overlay's controls do (the same functions the View controls ran). */
    private val controlsListener = object : PlayerControlsListener {
        override fun onBack() = finish()

        override fun onPlayPause() {
            togglePlayPause()
            scheduleHide()
        }

        override fun onBackToLive() {
            skipToLive()
            scheduleHide()
        }

        override fun onSide(forward: Boolean, xInWindow: Float, yInWindow: Float) {
            centreSide(forward, xInWindow, yInWindow)
            scheduleHide()
        }

        override fun onSeek(ms: Long) {
            scrubFromSet = false
            // The bar's dispose ends a drag too, and that can come as the page is torn down.
            if (lifecycle.currentState == Lifecycle.State.DESTROYED) return
            // Nothing known about the length yet (still loading): a drag here restarted the film.
            val to = if (hasTimeline()) ms.coerceIn(0L, player.duration) else null
            if (liveScrub.active) endScrub(to) else to?.let(player::seekTo)
            // The tick writes the position again.
            shownPositionS = -2L
            updateProgress()
            scheduleHide()
        }

        override fun onScrub(ms: Long) = showScrub(ms)

        override fun onTimeToggle() {
            if (isLive() || !hasTimeline()) return
            timeLeft = !timeLeft
            controlsUi.timeLeft = timeLeft
            settings.prefs.edit().putBoolean(KEY_TIME_LEFT, timeLeft).apply()
            com.fahadali.lumora.ui.common.Motion.tick(binding.root)
            updateProgress()
            scheduleHide()
        }

        override fun onCast() = showCastPanel()

        override fun onFavorite() {
            val ch = current ?: return
            lifecycleScope.launch {
                repo.setFavorite(playlistId, ch.url, !repo.isFavorite(playlistId, ch.url), ch)
                updateFavoriteButton()
            }
            scheduleHide()
        }

        override fun onLock() {
            com.fahadali.lumora.ui.common.Motion.confirm(binding.root)
            lock()
        }

        override fun onUnlock() {
            com.fahadali.lumora.ui.common.Motion.confirm(binding.root)
            unlock()
        }

        override fun onAction(slot: PlayerControlsState.ActionSlot) {
            handler.removeCallbacks(hideControls)
            // With keys, focus comes back to this slot when what it opens (a panel) closes.
            actionOpener = slot.key
            slot.run()
        }

        override fun onActionHeld(slot: PlayerControlsState.ActionSlot) {
            slot.hold?.invoke()
            scheduleHide()
        }

        override fun onPill() {
            if (!pillShown) return
            when (val a = pillAction) {
                is PillAction.Skip -> {
                    com.fahadali.lumora.ui.common.Motion.confirm(binding.root)
                    player.seekTo(a.endMs)
                }
                PillAction.StartOver -> startOverFromPill()
                null -> Unit
            }
            hideSkipPill()
        }
    }

    /** The action slot that last opened something (its key): focus goes back to it when that closes. */
    private var actionOpener: String? = null

    private fun updateFavoriteButton() {
        val ch = current ?: return
        lifecycleScope.launch {
            controlsUi.favorite = repo.isFavorite(playlistId, ch.url)
        }
    }

    private fun togglePlayPause() {
        if (stillWatchingFor != null) {
            stillWatchingContinue()
            return
        }
        // Loading cover, this title's stream not set yet: the stopped player still holds the previous
        // one (prepare would restart it behind the cover), or nothing (prepare = ENDED = autoplay / finish).
        if (coverFor != null && !coverMedia) return
        val state = player.playbackState
        // playWhenReady, not isPlaying: a stream stuck buffering is still "playing" as far as the
        // user is concerned, and isPlaying is false there, so the button started it again instead
        // of pausing it.
        if (player.playWhenReady && state != Player.STATE_IDLE && state != Player.STATE_ENDED) {
            player.pause()
        } else {
            if (state == Player.STATE_IDLE) player.prepare()
            // Resuming a paused live stream jumps back to the live edge, unless it went on coming in (LiveHold): then it goes
            // on where it was paused. A finished one restarts.
            if (state == Player.STATE_ENDED || (isLive() && !liveHold.held)) {
                liveHold.toLive()
                player.seekToDefaultPosition()
            }
            player.play()
        }
    }

    /** Pausing live TV: a paused channel goes on coming in and is played on from there. */
    private val liveHold by lazy { LiveHold(java.io.File(cacheDir, "live-hold"), unmetered = ::unmetered).apply { clean() } }

    private fun unmetered() = getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == false

    /** The live badge says how far behind it is, once that is worth saying. */
    private fun sayBehind() {
        controlsUi.behindLive = liveHold.behindMs.takeIf { isLive() && liveHold.possible && it >= LIVE_BEHIND_MS }
            ?.let { "\u2212" + android.text.format.DateUtils.formatElapsedTime(it / 1000) }
    }

    private fun skipToLive() {
        controlsUi.behindLive = null
        liveHold.toLive()
        player.seekToDefaultPosition()
        player.play()
    }

    /** Paused or playing again, by whatever did it. Not on mobile data: a paused channel would eat it unseen. */
    private fun holdLive(paused: Boolean) {
        if (!isLive() || !liveHold.possible) return
        if (paused) {
            if (unmetered() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) liveHold.hold()
        } else {
            liveHold.release()
            sayBehind()
        }
    }

    /** Movies / episodes are never live (even before anything has loaded); channels go by the stream. */
    private fun isLive(): Boolean {
        val ch = current
        if (queueMode || (ch != null && ch.kind != Kind.LIVE)) return false
        return player.isCurrentMediaItemLive || !player.isCurrentMediaItemSeekable || player.duration == C.TIME_UNSET
    }

    private fun setControlsVisible(visible: Boolean) {
        val show = visible && !isInPip() && !locked
        // Audio-only artwork steps back while the controls are up (they share the centre), and so
        // does the loading cover's logo (it sits where the play button is): the overlay's.
        overlays.controlsUp = show
        // The seek step may have changed in Settings since (and the length may be known now).
        if (show && !controlsShown) updateQueueButtons()
        controlsShown = show
        // The overlay brings them in (and out) on the motion scheme's springs: the bars slide, the
        // actions rise in start to end.
        controlsUi.shown = show
        subtitles.liftForControls(show)
        overlaysForControls = show
        placeOverlays()
        // The last lines said go with the controls (and come with them, paused).
        updateSaidCard()
        handler.removeCallbacks(progressTick)
        if (show) {
            handler.post(progressTick)
            scheduleHide()
        }
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideControls)
        // Not while a finger is on the bar (a rebuffer ending mid-drag called this): the lift does.
        if (controlsUi.seek.scrubbing) return
        // Also over the loading cover: nothing plays yet, and the controls dim its logo.
        if (player.isPlaying || coverFor != null) handler.postDelayed(hideControls, CONTROLS_TIMEOUT_MS)
    }

    // ── The labelled actions (Lumora Cinematic, D-07, docs 5.6; M3E icon + label buttons) ──

    /** What the row last showed, as a number ([actionsKeyNow]); null: build it again. */
    private var actionsKey: Long? = null
    /** Bumped whenever the tracks change: Subtitles' and Audio's states and Quality follow them. */
    private var tracksVersion = 0

    /**
     * One action the row or More offers: its [id] (its place, [PlayerActions]), its Material Symbol,
     * its [name] (the label), its [state] (what's on: the label's second half, "Subtitles · EN"; null:
     * nothing), the [value] More shows at its row's end, the full words read out, and what a tap does
     * (the same function the pill ran before).
     */
    private class PlayerAction(
        val id: ActionId,
        val icon: ImageVector,
        val name: String,
        val state: String?,
        val value: String?,
        val description: String,
        val hold: (() -> Unit)? = null,
        val run: () -> Unit,
    )

    /** A queue's next episode is offered (R1-03): not at the last one, on Bedtime's last episode, nor while the Up next card offers it. */
    private fun nextWanted(): Boolean =
        queueMode && index < channels.lastIndex && !bedtime.onLastEpisode && upNextCard?.showing != true

    /**
     * The channel list is offered (R3-06, P66): a list to zap through, or any channel of a playlist's
     * live list, even alone in its group (the list switches to the other groups).
     */
    private fun channelListWanted(): Boolean = channels.size > 1 || zapKey != null

    /** A live channel's programme guide (Xtream's EPG): the condition the top bar's guide button had. */
    private fun guideWanted(): Boolean {
        val ch = current ?: return false
        return ch.kind == Kind.LIVE && ch.streamId != null && xtream != null
    }

    /**
     * What the row shows, as one number: it is built again only when this changes. It runs on every
     * progress tick, so it allocates nothing (no strings, no lists); what More shows is worked out
     * when More opens.
     */
    private fun actionsKeyNow(): Long {
        var h = 17L
        h = h * 31 + (if (isLive()) 1 else 0)
        h = h * 31 + (if (isStremio) 1 else 0)
        h = h * 31 + (if (queueMode) 1 else 0)
        h = h * 31 + channels.size
        h = h * 31 + index
        h = h * 31 + previousIndex
        h = h * 31 + System.identityHashCode(current)
        h = h * 31 + tracksVersion
        h = h * 31 + (if (player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) 1 else 0)
        h = h * 31 + player.playbackParameters.speed.toRawBits()
        h = h * 31 + (fromStart?.startMs ?: 0L)
        h = h * 31 + (if (liveReturn != null) 1 else 0)
        h = h * 31 + (if (nextWanted()) 1 else 0)
        h = h * 31 + (if (guideWanted()) 1 else 0)
        h = h * 31 + (if (zapKey != null) 1 else 0)
        h = h * 31 + (if (externalTarget() != null) 1 else 0)
        h = h * 31 + chapters.size
        h = h * 31 + resources.configuration.screenWidthDp
        return h
    }

    /**
     * Every action there is right now and what it says, under the same conditions as before D-07.
     * Labels carry state ("Subtitles · EN", "Audio · EN 5.1", "Speed · 1.25×"); the spoken words
     * stay full sentences.
     */
    private fun playerActions(): List<PlayerAction> {
        val live = isLive()
        val ch = current
        val off = getString(R.string.off)
        val out = ArrayList<PlayerAction>(ActionId.entries.size)
        fun add(id: ActionId, icon: ImageVector, name: String, state: String?, description: String, value: String? = state, hold: (() -> Unit)? = null, run: () -> Unit) {
            out += PlayerAction(id, icon, name, state, value, description, hold, run)
        }
        fun said(what: String, state: String?) = state?.let { getString(R.string.cine_player_desc_state, what, it) } ?: what

        // A queue: its next episode and its episodes (they were the centre's side buttons, where a
        // stray tap started another episode). Live channel lists: the channels.
        if (nextWanted()) add(ActionId.NEXT, LumoraIcons.next, getString(R.string.next_episode), null, getString(R.string.next_episode)) { zap(1) }
        if (queueMode && channels.size > 1) add(ActionId.EPISODES, PlayerIcons.episodes, getString(R.string.episodes), null, getString(R.string.episodes)) { showEpisodes() }
        if (ch?.kind == Kind.LIVE && !queueMode && channelListWanted()) {
            add(ActionId.CHANNELS, PlayerIcons.channels, getString(R.string.channels), null, getString(R.string.channels)) {
                setControlsVisible(false)
                drawer.open(channels, index, zapKey)
            }
        }
        // Subtitles: the language showing ("EN"; "On" when it doesn't say); nothing while they're off.
        // A tap opens the tracks at once (R2-08).
        val subsOn = !player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val text = selectedText()?.takeIf { subsOn }
        val subs = text?.let { shortLanguage(it.language) ?: getString(R.string.subs_on_short) }
        val subsWords = text?.let { languageName(it.language).ifEmpty { null } ?: subs } ?: off
        add(ActionId.SUBTITLES, LumoraIcons.subtitles, getString(R.string.subtitles), subs,
            said(getString(R.string.subtitles), subsWords), value = subs ?: off, hold = ::toggleSubtitles) { showSubtitleTracks() }
        // Audio: its language and surround ("EN 5.1"), when the stream says.
        val a = selectedAudio()
        val audio = a?.let { f -> listOfNotNull(shortLanguage(f.language), channelLayout(f.channelCount)).joinToString(" ").ifEmpty { null } }
        val audioWords = a?.let { f -> listOfNotNull(languageName(f.language).ifEmpty { null }, channelLayout(f.channelCount)).joinToString(" ").ifEmpty { null } }
        add(ActionId.AUDIO, LumoraIcons.audio, getString(R.string.cine_player_audio), audio,
            said(getString(R.string.audio_track), audioWords)) { showAudioTracks() }
        if (isStremio) add(ActionId.SOURCES, PlayerIcons.sources, getString(R.string.sources), null, getString(R.string.sources)) { showSources() }
        if (ch != null && guideWanted()) {
            add(ActionId.GUIDE, PlayerIcons.guide, getString(R.string.cine_player_guide), null, getString(R.string.guide)) {
                startActivity(com.fahadali.lumora.ui.guide.GuideActivity.intent(this, ch.id))
            }
        }
        if (!live) {
            val speed = player.playbackParameters.speed
            val state = if (abs(speed - 1f) > 0.01f) speedText(speed) else null
            add(ActionId.SPEED, LumoraIcons.speed, getString(R.string.cine_player_speed), state,
                said(getString(R.string.playback_speed), state), value = state ?: speedText(1f)) { showSpeed() }
        }
        if (chapters.isNotEmpty()) add(ActionId.CHAPTERS, PlayerIcons.chapters, getString(R.string.chapters), null, getString(R.string.chapters)) { showChapters() }
        // Quality only when there's a choice (one track made it an action that did nothing).
        val qualities = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.sumOf { g -> (0 until g.length).count { g.isTrackSupported(it) } }
        if (qualities > 1) {
            add(ActionId.QUALITY, PlayerIcons.quality, getString(R.string.quality), null, getString(R.string.quality),
                value = player.videoFormat?.let { qualityName(it.width, it.height) }) { showQuality() }
        }
        // Live: the programme from its start (catch-up); watching that: back to live.
        if (fromStart != null && live) add(ActionId.FROM_START, PlayerIcons.fromStart, getString(R.string.cine_player_from_start), null, getString(R.string.from_start)) { playFromStart() }
        if (liveReturn != null && queueMode) add(ActionId.BACK_TO_LIVE, LumoraIcons.live, getString(R.string.back_to_live), null, getString(R.string.back_to_live)) { backToLive() }
        channels.getOrNull(previousIndex)?.takeIf { !queueMode }?.let { prev ->
            add(ActionId.LAST_CHANNEL, PlayerIcons.lastChannel, getString(R.string.cine_player_last_channel), null,
                getString(R.string.last_channel, prev.name), value = prev.name) { jumpTo(previousIndex) }
        }
        // Always in More: Boost, Sleep timer, Stream info, Open in, Multi-view, the picture shape.
        val boost = BOOST_STEPS.getOrNull(boostLevel)?.first?.takeIf { boostLevel > 0 }
        add(ActionId.BOOST, PlayerIcons.boost, getString(R.string.boost), boost,
            boost?.let { getString(R.string.boost_on, it) } ?: getString(R.string.boost), value = boost ?: off) { showPicture() }
        val sleep = sleepState()
        add(ActionId.SLEEP, LumoraIcons.sleep, getString(R.string.sleep_timer), sleep,
            said(getString(R.string.sleep_timer), sleep), value = sleep ?: off) { showSleepTimer() }
        add(ActionId.STREAM_INFO, LumoraIcons.info, getString(R.string.stream_info), null, getString(R.string.stream_info)) { showStreamInfo() }
        // Only a link another app can play, with its headers (P64): not a torrent, a file of ours or DRM.
        if (externalTarget() != null) {
            add(ActionId.OPEN_IN, PlayerIcons.openIn, getString(R.string.open_in), null, getString(R.string.open_in)) { openExternally() }
        }
        ch?.takeIf { it.kind == Kind.LIVE && it.id >= 0 }?.let { m ->
            add(ActionId.MULTIVIEW, PlayerIcons.multiview, getString(R.string.multiview), null, getString(R.string.multiview)) {
                startActivity(com.fahadali.lumora.multiview.MultiViewActivity.intent(this, playlistId, longArrayOf(m.id)))
                finish()
            }
        }
        if (ch != null && isStremio && pickedStreams[ch.url] != null) {
            add(ActionId.WRONG_VIDEO, Icons.Rounded.Block, getString(R.string.wrong_video), null, getString(R.string.wrong_video)) { wrongVideo() }
        }
        val shape = getString(AspectMode.from(resizeModeIndex).label)
        add(ActionId.ASPECT, LumoraIcons.aspect, getString(R.string.cine_player_picture_shape), shape,
            said(getString(R.string.cine_player_picture_shape), shape)) { showPicture() }
        return out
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

    /**
     * The labelled actions under the seek bar: what's available and what it says ([playerActions]),
     * placed by [PlayerActions] (at most six from 640dp wide, four below, then More), each an M3E
     * icon + label button in slots of one width, centred, never scrolling (the overlay sizes the
     * slots and picks each label that fits). Built again only when what it shows changes
     * ([actionsKeyNow]); a slot keeps its place (and a key's focus) across rebuilds.
     */
    private fun updateActions() {
        val key = actionsKeyNow()
        if (key == actionsKey) return
        actionsKey = key
        val all = playerActions()
        val slots = PlayerActions.slots(PlayerActions.split(all.map { it.id }, resources.configuration.screenWidthDp))
        controlsUi.actions = slots.map { slot ->
            when (slot) {
                is PlayerActions.Slot.Action -> {
                    val a = all.first { it.id == slot.id }
                    val state = a.state
                    val labels: List<String> = when {
                        // The narrowest slots: "Next".
                        a.id == ActionId.NEXT -> listOf(a.name, getString(R.string.cine_player_next_short))
                        // "Subtitles · EN", else "Subtitles": a bare "EN" read as a stray value.
                        state != null -> listOf(getString(R.string.cine_player_label_state, a.name, state), a.name)
                        else -> listOf(a.name)
                    }
                    PlayerControlsState.ActionSlot(a.id, a.icon, labels, a.description, a.hold, a.run)
                }
                PlayerActions.Slot.More -> PlayerControlsState.ActionSlot(
                    null, LumoraIcons.more, listOf(getString(R.string.cine_player_more)), getString(R.string.more_options),
                ) { showMore() }
            }
        }
    }

    /**
     * More: the actions that aren't in the row (Boost, Sleep timer, Stream info, Open in, Multi-view,
     * Picture shape, and whatever didn't fit), one 56dp row each with what's on at its end. A pick
     * runs what the action does; a panel it opens takes More's place.
     */
    private fun showMore() {
        val all = playerActions()
        val more = PlayerActions.split(all.map { it.id }, resources.configuration.screenWidthDp).more
        val items = more.mapNotNull { id -> all.firstOrNull { it.id == id } }
        if (items.isEmpty()) return
        sheet.menu(getString(R.string.cine_player_more), items.map { PlayerSheet.MenuItem(it.icon, it.name, it.value) }) { i ->
            items.getOrNull(i)?.run?.invoke()
        }
    }

    /** The sleep timer in a word: "30 min", "Off at 23:00", "End of episode", "2 episodes"; null: off. */
    private fun sleepState(): String? = when (bedtime.mode) {
        null -> null
        is BedtimeController.Mode.Minutes -> bedtime.deadline?.let {
            getString(R.string.r2p_minutes, ((it - System.currentTimeMillis()) / 60_000).coerceAtLeast(1).toInt())
        }
        else -> bedtimeLabel()
    }

    /** The length is known and it's this item's (not the loading cover over the last one's). */
    private fun hasTimeline(): Boolean =
        player.duration != C.TIME_UNSET && player.duration > 0 && (coverFor == null || coverMedia)

    /**
     * The seek row, on every progress tick (twice a second while the controls are up). It writes
     * nothing that hasn't changed and makes no new strings unless a shown second, the end time's
     * minute or the marks changed (nothing allocated per tick otherwise): the bar's numbers are
     * plain writes into the kit's seek state (the track redraws, nothing recomposes).
     */
    private fun updateProgress() {
        updateActions()
        updateQueueButtons()
        updateSaidCard()
        val live = isLive()
        controlsUi.live = live
        if (live) controlsUi.endsAt = null
        if (live) updateProgramme()
        if (live || controlsUi.seek.scrubbing) return
        // Still loading (no length yet, or the cover is up without this item's media): a quiet bar,
        // not the previous item's numbers or nonsense, and no seeking.
        val seek = controlsUi.seek
        if (!hasTimeline()) {
            seek.update(0L, 0L, 0L)
            showTimes(-1L, -1L)
            if (marksSkips != null) seek.setMarks(emptyList())
            marksSkips = null
            controlsUi.endsAt = null
            shownEndsMinute = -2L
            return
        }
        val duration = player.duration.coerceAtLeast(1)
        val position = player.currentPosition
        seek.update(position.coerceIn(0L, duration), player.bufferedPosition.coerceIn(0L, duration), duration)
        showTimes(position, duration)
        // Its intro and credits on the bar (IntroDB, AniSkip); worked out again only when they change.
        val marksOn = skipsFor == current?.url
        if (skips !== marksSkips || duration != marksDuration || marksOn != marksMatched) {
            marksSkips = skips
            marksDuration = duration
            marksMatched = marksOn
            seek.setMarks(
                SeekMarkMath.marks(
                    skipsHere().map {
                        SeekMarkMath.Span(
                            it.type == com.fahadali.lumora.data.SkipSegments.Type.CREDITS,
                            it.type == com.fahadali.lumora.data.SkipSegments.Type.INTRO,
                            it.startMs, it.endMs,
                        )
                    },
                    duration,
                ),
            )
        }
        // "Ends at 22:41" at this pace, in the phone's own 12 / 24 h: a new string once a minute.
        val endsAt = ScrubText.endsAtMs(System.currentTimeMillis(), position, duration, player.playbackParameters.speed)
        val minute = if (endsAt < 0) -1L else endsAt / 60_000L
        val after = controlsUi.subtitle.isNotBlank()
        if (minute != shownEndsMinute || after != shownEndsAfter) {
            shownEndsMinute = minute
            shownEndsAfter = after
            controlsUi.endsAt = if (endsAt < 0) {
                null
            } else {
                // Plain "Ends at 22:41": the controls join it to the quality line themselves.
                getString(R.string.cine_player_ends_at, clock(endsAt))
            }
        }
    }

    /**
     * Live: how far into the programme on now it is, for the live row's bar (a plain float write,
     * only when it moved a visible step). Past its end the bar stays full until the guide says more.
     */
    private fun updateProgramme() {
        val p = controlsUi.programme ?: return
        val f = ((System.currentTimeMillis() - p.startMs).toFloat() / (p.endMs - p.startMs)).coerceIn(0f, 1f)
        if (kotlin.math.abs(f - controlsUi.programmeProgress) >= 0.001f) controlsUi.programmeProgress = f
    }

    /** What the seek row's times and marks last showed (seconds; -2: nothing yet), see [updateProgress]. */
    private var shownPositionS = -2L
    private var shownEndS = -2L
    private var shownTimeLeft = false
    private var shownEndsMinute = -2L
    private var shownEndsAfter = false
    private var marksSkips: List<com.fahadali.lumora.data.SkipSegments.Segment>? = null
    private var marksDuration = -1L
    private var marksMatched = false

    /**
     * The seek row's two times: [positionMs] and the length (or the time left), "--:--" for -1.
     * Written only when a shown second changes (or the end switches to the time left and back).
     */
    private fun showTimes(positionMs: Long, durationMs: Long) {
        val pos = if (positionMs < 0) -1L else positionMs / 1000
        if (pos != shownPositionS) {
            shownPositionS = pos
            controlsUi.position = if (pos < 0) "--:--" else formatTime(positionMs)
        }
        val left = timeLeft && durationMs >= 0
        val end = if (durationMs < 0) -1L else (if (left) (durationMs - positionMs).coerceAtLeast(0) else durationMs) / 1000
        if (end != shownEndS || left != shownTimeLeft) {
            shownEndS = end
            shownTimeLeft = left
            controlsUi.duration = when {
                durationMs < 0 -> "--:--"
                left -> ScrubText.left(durationMs - positionMs)
                else -> formatTime(durationMs)
            }
        }
    }

    // ── Scrubbing (R2-08, P60): the bubble over the thumb, the length / time left ──

    /** The total time shows the time left instead (remembered in prefs). */
    private var timeLeft = false
    /** Where the drag started: the bubble's jump is from here. */
    private var scrubFromMs = 0L
    /** A drag is under way and [scrubFromMs] is its start. */
    private var scrubFromSet = false
    /** The last spot the drag was at (a frame that arrives later is shown only if it's still there). */
    private var scrubAtMs = 0L
    /** The film follows the finger on the timeline ([LiveScrub]). */
    private val liveScrub by lazy { LiveScrub(player) }
    /** What plays now can be looked through that way: a file on the phone, or a film's own link. */
    private var scrubsLive = false
    private var scrubsLink = false

    /** Where the title is: while a finger looks through it, where that began. */
    private fun placeNow(): Long = liveScrub.from ?: player.currentPosition

    /** The finger lifted at [atMs]. The states since the drag began were kept from the screen: it catches up. */
    private fun endScrub(atMs: Long?) {
        liveScrub.end(atMs)
        val waits = player.playbackState == Player.STATE_BUFFERING
        setSpinner(waits)
        controlsUi.playVisible = !waits
    }

    private fun canScrubLive() = scrubsLive && sourceSetFor == current?.url && (!scrubsLink || !app.isMetered())

    /**
     * A finger drags the bar to [target]: the bubble (in the overlay) says where and how far, with a
     * file's frame there; the position follows the finger. It seeks when the finger lifts.
     */
    private fun showScrub(target: Long) {
        if (!hasTimeline()) return
        if (!scrubFromSet) {
            scrubFromSet = true
            scrubFromMs = player.currentPosition
            // The controls stay up while a finger is on the bar.
            handler.removeCallbacks(hideControls)
            if (canScrubLive()) hideSkipPill()
        }
        scrubAtMs = target
        controlsUi.position = formatTime(target)
        // The tick writes the position again once the finger lets go.
        shownPositionS = -2L
        controlsUi.scrubTime = ScrubText.clock(target)
        controlsUi.scrubJump = ScrubText.jump(target - scrubFromMs)
        controlsUi.scrubChapter = chapterName(Chapters.at(chapters, target))
        if (canScrubLive()) liveScrub.to(target)
    }

    /** The chapters of what plays (its file's own); empty: none, or not read yet. */
    private var chapters: List<Chapter> = emptyList()
    private var chaptersJob: Job? = null
    private val chapterStrip = ChapterStripState({ Chapters.at(chapters, player.currentPosition) }) { i -> jumpToChapter(i) }

    private fun chapterName(i: Int): String? = chapters.getOrNull(i)?.let { it.name ?: getString(R.string.chapter_n, i + 1) }

    /**
     * Reads [target]'s chapters once the film runs with something in hand, so it never competes with the start. A file or a Stremio
     * title only ([link]): an IPTV account may allow one connection.
     */
    private fun findChapters(target: ChannelEntity, link: Boolean) {
        lineUp.film(target.url)
        chaptersJob?.cancel()
        chapters = emptyList()
        chapterStrip.cards = emptyList()
        chapterStrip.playing = -1
        controlsUi.scrubChapter = null
        controlsUi.seek.setChapters(emptyList())
        val url = target.url
        val local = url.startsWith("/") || url.startsWith("file:") || url.startsWith("content:")
        if (!local && !link) return
        val torrent = url.startsWith("http://127.") || url.startsWith("http://localhost")
        if (!local && !torrent && !ScrubText.framesFrom(url)) return
        val bytes = sources.bytesOf(url, if (local) emptyMap() else sources.headersOf(target, playlistUserAgent), if (torrent) TORRENT_HEAD else Long.MAX_VALUE)
        chaptersJob = lifecycleScope.launch {
            while (!firstFrameShown || !hasTimeline() || player.totalBufferedDuration < minOf(10_000L, player.duration - player.currentPosition - 1000)) delay(1000)
            val found = try {
                withTimeoutOrNull(12_000) { runInterruptible(Dispatchers.IO) { Chapters.read(bytes) } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }.orEmpty().filter { it.startMs < player.duration }
            if (found.size < 2) return@launch
            chapters = found
            controlsUi.seek.setChapters(Chapters.cuts(found, player.duration))
            updateActions()
        }
    }

    private fun jumpToChapter(i: Int) {
        val c = chapters.getOrNull(i) ?: return
        player.seekTo(c.startMs)
        chapterStrip.playing = i
    }

    private fun showChapters() {
        chapterStrip.cards = chapters.mapIndexed { i, c -> ChapterStripState.Card(chapterName(i).orEmpty(), ScrubText.clock(c.startMs)) }
        chapterStrip.playing = chapterStrip.at()
        openDock(getString(R.string.chapters), CHAPTER_STRIP_DP, {}) { ChapterStrip(chapterStrip) }
    }

    /** What plays now is [target]: whether it can follow the finger, a file on the phone or ([link]) a film's own link. */
    private fun scrubFrames(target: ChannelEntity, link: Boolean) {
        val url = target.url
        val local = url.startsWith("/") || url.startsWith("file:") || url.startsWith("content:")
        scrubsLink = !local
        scrubsLive = local || (link && ScrubText.framesFrom(url))
    }

    /**
     * The player's own notice, dark like the rest of it ([long]: a sentence to read, e.g. why a
     * source can't be cast). The app's Snackbar showed light over the picture.
     */
    private fun showBanner(text: String, long: Boolean = false, busy: Boolean = false) {
        notice.show(text, busy)
        handler.removeCallbacks(hideBanner)
        handler.postDelayed(hideBanner, if (long || busy) 4500 else 2000)
    }

    /**
     * Loading messages: under the logo while the loading cover is up, else in the notice as before
     * ([busy]: something is under way, so the notice leads with the LoadingIndicator).
     */
    private fun showStatus(text: String, busy: Boolean = false) {
        if (coverFor == null) {
            showBanner(text, busy = busy)
            return
        }
        // Invisible (never gone) when empty: the overlay keeps its line.
        overlays.cover.status = text
    }

    /** The centre spinner; the loading cover shows progress its own way. */
    private fun setSpinner(on: Boolean) {
        showBuffering(on && coverFor == null)
    }

    /**
     * The centre LoadingIndicator, and what the overlay knows of it: an item opening without a loading cover shows its title,
     * Back and the title's wash until the first frame (PlayerControlsState.opening).
     */
    private fun showBuffering(on: Boolean) {
        overlays.buffering = on
        controlsUi.spinnerShown = on
        controlsUi.opening = on && !firstFrameShown && !errorShown && coverFor == null && !isInPip()
    }

    // ── Lumora: the title's palette (docs/DESIGN_IDENTITY.md "As built" E, B.8, D.2) ───

    /** The palette key of the item playing (PaletteStore.keyFor: a show's episodes share one). */
    private var paletteKey: String? = null
    /** That key's palette once known (null: not yet, or no art: the system's colours). */
    private var titlePalette: ArtPalette? = null
    private var paletteJob: Job? = null

    /** The palette's frames (600 ms fades included): everything that wears it repaints. */
    private val onLumen: (LumenHost.Frame) -> Unit = { f -> applyArt(f.art, settled = f.t >= 1f) }

    /**
     * The colours of [ch]'s title. Known (it was just on Home or its page, or on disk from an
     * earlier day): at once. Not known: an item with a loading cover keeps what's up until the
     * cover's art is in ([paletteFromCover]); anything else (a live channel, no art) takes the
     * system's. The same key again (the next episode, a retry, another source) changes nothing.
     */
    private fun followTitlePalette(ch: ChannelEntity) {
        val key = PaletteStore.keyFor(ch.url)
        if (key == paletteKey) return
        paletteKey = key
        paletteJob?.cancel()
        paletteJob = null
        val known = if (LumoraPrefs.livingArt(this)) PaletteStore.cached(key) else null
        titlePalette = known
        // LumenHost fades 600 ms (Motion.STANDARD), or snaps in the activity's first 300 ms: the
        // first title shows in its colours from the first frame.
        if (known != null || !wantsCover(ch) || isInPip()) lumen.show(known, this)
    }

    /**
     * The cover's art is in Coil's cache (the backdrop shown, the poster stand-in, or the search
     * is over: [final]): the title's palette from it, once. While a backdrop may still come, a
     * poster waits for it (first good artwork wins: never a second palette mid-view).
     */
    private fun paletteFromCover(final: Boolean = false) {
        val key = paletteKey ?: return
        val ch = current ?: return
        if (PaletteStore.keyFor(ch.url) != key || titlePalette != null) return
        if (!LumoraPrefs.livingArt(this)) return
        val backdrop = coverBackdropUrl
        val poster = coverPoster(ch)
        if (backdrop == null && !final && coverArtJob?.isActive == true) return
        if (backdrop == null && poster == null) {
            if (final) {
                lumen.show(null, this)
                updateCoverField()
            }
            return
        }
        if (paletteJob?.isActive == true) return
        paletteJob = lifecycleScope.launch {
            // Cache only (PaletteStore.of never fetches): null when neither picture is in it.
            val p = PaletteStore.of(this@PlayerActivity, key, backdrop, poster)
            if (paletteKey != key) return@launch
            if (p != null) {
                titlePalette = p
                lumen.show(p, this@PlayerActivity)
            } else if (final) {
                lumen.show(null, this@PlayerActivity)
            }
            updateCoverField()
        }
    }

    /**
     * The loading cover's field (AB D.2): under the backdrop (38%, the old dim's inverse), a STILL
     * field of the title's own colours, so the cover reads as the title's light, not a grey wash.
     * Built by the overlay from art already in Coil's cache (never a fetch), in the dark tone. It
     * changes once: from the palette's flat deep to the art, when the backdrop (or, when there is
     * none, the poster) and the palette are both in. Living art off: no field, the black cover.
     */
    private fun updateCoverField() {
        if (!LumoraPrefs.livingArt(this)) {
            overlays.cover.field = null
            return
        }
        if (coverFor == null) return
        // The palette is being made from the art that just came: the field waits for it (one change).
        if (titlePalette == null && paletteJob?.isActive == true) return
        val ch = current
        val backdrop = coverBackdropUrl
        val poster = if (backdrop == null && coverArtJob?.isActive != true && ch != null) coverPoster(ch) else null
        val field = CoverField(titlePalette, backdrop, poster)
        if (overlays.cover.field != field) overlays.cover.field = field
    }

    /** The cover's logo and lines: aside for the recap and the error card, dimmed under the controls. */
    private fun updateCoverContent() {
        overlays.cover.contentHidden = recapFor != null || errorShown
    }

    /**
     * Everything still a View that wears the title's colours, from [a] (the art roles on screen,
     * mid-fade the blend): colours only, no layout, cheap enough for each frame of a fade.
     * [settled]: the fade's last frame (the Cast button asks the cast framework, so only then).
     */
    private fun applyArt(a: Roles, settled: Boolean = true) {
        art = a
        // The controls, the overlays (cover, HUDs, cards), the panels and the deck's Compose part
        // take the title's scheme from LumoraTheme (it follows this activity's LumenHost by
        // itself): only the Views left here.
        upNextCard?.setPalette(a)
        postPlayCard?.setPalette(a)
        deckRef?.setPalette(a)
        if (settled) updateCastButton()
    }

    // ── Loading cover (Stremio films / episodes; IPTV ones with a page, R3-06) ───

    /** The title the loading cover is up for (null = down). */
    private var coverFor: String? = null
    /** The cover's own stream is set: a READY now is this item's, never the previous one's. */
    private var coverMedia = false
    /** Logo fill so far. Only grows: torrent and buffer numbers can step back. */
    private var coverFill = 0f
    /** Fill reached before the player began buffering (a torrent's opening); the buffer fills the rest. */
    private var coverBase = 0f
    /** The title the cover's art is for ("series:tt123": every episode shares its show's). Same title, same art. */
    private var coverArtKey: String? = null
    private var coverArtJob: Job? = null
    /** Backdrop / logo found for [coverArtKey] (null: still looking, or it has none). */
    private var coverBackdropUrl: String? = null
    private var coverLogoUrl: String? = null
    /** The next queue item whose cover art was fetched ahead of time. */
    private var warmedNext: String? = null

    /**
     * Stremio films / episodes (not Stremio's live TV channels), and IPTV films / episodes of an
     * Xtream playlist that have a page of their own (R3-06, P63). Catch-up "From the start" and
     * guide replays are queued as films with no page: they never get a channel logo as their cover.
     * [at]: the item's place in the queue.
     */
    private fun wantsCover(ch: ChannelEntity, at: Int = index): Boolean =
        PlayerRules.wantsCover(ch.url, xtream != null, pageKindOf(ch, at))

    /** A Stremio title's cover (its addons' subtitles: the Subtitles panel's "Online" tab). */
    private fun stremioCover(ch: ChannelEntity): Boolean = PlayerRules.wantsCover(ch.url, xtream = false, pageKind = null)

    /** Each queued page's kind (MOVIE / SERIES), by its row id, looked up before it plays. */
    private val pageKinds = HashMap<Long, String?>()

    /** The kind of the page of [ch] at [at] in the queue (null: no page, or not known). */
    private fun pageKindOf(ch: ChannelEntity, at: Int = index): String? {
        if (!queueMode) return null
        val id = queueItems.getOrNull(at)?.takeIf { it.url == ch.url }?.detailsChannelId ?: return null
        return pageKinds[id]
    }

    /** [items]' pages' kinds (one lookup per page: a season's episodes share their show's). Real answers only. */
    private suspend fun lookUpPageKinds(items: List<QueueItem>) {
        for (id in items.filter { !it.url.startsWith("stremio:") }.mapNotNullTo(LinkedHashSet()) { it.detailsChannelId }) {
            if (id in pageKinds) continue
            try {
                pageKinds[id] = repo.getChannel(id)?.kind
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Not known: no cover this time; asked again with the next queue.
            }
        }
    }

    // The cover's layout (the logo box ~55% of the screen wide but at most 280dp, at most 80dp tall,
    // wrapped to the logo's shape; the name at most 70% wide) is the overlay's: a fold lays it out
    // again for the new screen by itself (player/overlays CoverContent).

    /**
     * Stremio / Nuvio style while a title starts (first open, next episode, another source): its
     * backdrop under a 62% dim and its logo filling with colour as the source is found, the torrent
     * connects and the stream buffers, the accent line sweeping under it. Down at READY (fade), on
     * an error and in PiP.
     */
    private fun showLoadingCover(ch: ChannelEntity) {
        if (isInPip()) {
            hideLoadingCover(fade = false)
            return
        }
        coverFor = ch.url
        coverMedia = false
        coverFill = 0f
        coverBase = 0f
        handler.removeCallbacks(coverTick)
        // What was playing stops now: no sound behind the cover, and no READY of its own to lift it.
        player.stop()
        val cover = overlays.cover
        cover.fadeOut = false
        cover.shown = true
        showBuffering(false)
        handler.removeCallbacks(hideBanner)
        notice.hide()

        // Episodes: the show's logo / name, "S1 E3 · Pilot" under it (Stremio and Xtream alike).
        val heading = episodeHeading(ch)
        val title = com.fahadali.lumora.ui.common.Titles.clean(heading?.show ?: ch.name)
        cover.title = title
        cover.episode = heading?.let(::episodeLineOf)
        cover.status = ""
        updateCoverContent()
        if (controlsShown) scheduleHide()

        // Same title as before (next episode, another source): its art stays put, no flash.
        // Another title: its blurred poster at once, the backdrop and logo as they arrive.
        val artKey = artKeyOf(ch)
        if (artKey == null || artKey != coverArtKey) resetCoverArt(ch, artKey)
        // A new load fills from empty (the last one ended full); until there's a number it waves.
        cover.progress = 0f
        // Still missing (none found, or the last try failed offline): look again, keeping what's up.
        // An IPTV title has no logo to look for: its name is its title (DISPLAY_M).
        val stremio = ch.url.startsWith("stremio:")
        if (artKey != null && coverArtJob?.isActive != true && (coverBackdropUrl == null || (stremio && coverLogoUrl == null))) {
            val job = if (stremio) findCoverArt(ch.url, artKey) else findXtreamCoverArt(ch, artKey)
            coverArtJob = job
            // Lumora: the search is over. No backdrop found: the palette and the field make do
            // with the poster (or the system's colours when there is none).
            job.invokeOnCompletion { handler.post { if (coverArtJob === job) paletteFromCover(final = true) } }
        }
        // Lumora: the cover glows in the title's colours (AB D.2): the field under the backdrop.
        updateCoverField()
    }

    /**
     * The title whose art [ch] (at [at] in the queue) shows: "stremio:series:tt123:1:2" ->
     * "series:tt123"; an Xtream film or episode -> "xtream:<its page's row>" (a show's episodes keep
     * their art in place). Null: no title to go by.
     */
    private fun artKeyOf(ch: ChannelEntity, at: Int = index): String? {
        Stremio.parseKey(ch.url)?.let { (type, id) -> return "$type:${coverTitleId(id)}" }
        return queueItems.getOrNull(at)?.takeIf { it.url == ch.url }?.detailsChannelId?.let { "xtream:$it" }
    }

    /** The title's own id, without the episode part ("tt123:1:2" -> "tt123", "tmdb:1399:1:2" -> "tmdb:1399"). */
    private fun coverTitleId(id: String): String =
        if (id.startsWith("tt")) id.substringBefore(':') else Stremio.splitForImdb(id)?.first ?: id

    /** The poster the rows showed for this item (already in the image cache). */
    private fun coverPoster(ch: ChannelEntity, at: Int = index): String? =
        queueItems.getOrNull(at)?.takeIf { it.url == ch.url }?.poster ?: ch.logo?.takeIf { it.isNotBlank() }

    /** Same size / scale for the cover's poster and its warm-up, so the warmed one is a memory hit. */
    private fun ImageRequest.Builder.coverPosterShape(): ImageRequest.Builder =
        size(COVER_POSTER_PX).precision(coil3.size.Precision.INEXACT).scale(coil3.size.Scale.FILL)

    /**
     * Backdrop requests (the cover's and the warm-up's: same shape, so the warmed one is a memory hit).
     * Screen-sized, never the file's own size: addon backdrops can be 4K originals (~33 MB decoded).
     */
    private fun coverBackdropRequest(url: String): ImageRequest {
        val dm = resources.displayMetrics
        return ImageRequest.Builder(this).data(url)
            .size(maxOf(dm.widthPixels, dm.heightPixels), minOf(dm.widthPixels, dm.heightPixels))
            .precision(coil3.size.Precision.INEXACT)
            .scale(coil3.size.Scale.FILL)
            .build()
    }

    /** Another title: its art starts over from the poster; the old backdrop and logo go. */
    private fun resetCoverArt(ch: ChannelEntity, artKey: String?) {
        coverArtJob?.cancel()
        coverArtJob = null
        coverArtKey = artKey
        coverBackdropUrl = null
        coverLogoUrl = null
        val cover = overlays.cover
        cover.backdrop = null
        cover.backdropInstant = false
        cover.poster = null
        coverPosterLoad?.dispose()
        coverPosterLoad = null
        val posterUrl = coverPoster(ch)
        if (posterUrl != null) {
            val key = artKey
            coverPosterLoad = imageLoader.enqueue(
                ImageRequest.Builder(this).data(posterUrl).coverPosterShape()
                    .target(onSuccess = { image ->
                        if (coverArtKey != key) return@target
                        cover.poster = image.toBitmap().asImageBitmap()
                        // Lumora: an IPTV title with a poster only takes its colours from it (once the
                        // search for a backdrop is over: first good artwork wins).
                        paletteFromCover()
                    })
                    .build(),
            )
        }
        // The old title's logo off (the name shows until this one's is in).
        cover.logo = null
    }

    /** The cover's poster on its way (a new title cancels it). */
    private var coverPosterLoad: coil3.request.Disposable? = null

    /**
     * The cover's backdrop and logo: MetaHub's first (known from the key, nothing to wait for), then,
     * when MetaHub has none or the title isn't keyed by IMDb (tmdb: / kitsu: catalogues, which have
     * no MetaHub address at all), the addon meta's own art. The meta is only asked for then: it's
     * often cached already (details page, the season fetch), and a series' meta can be large.
     */
    private fun findCoverArt(url: String, artKey: String): Job = lifecycleScope.launch {
        val (type, id) = Stremio.parseKey(url) ?: return@launch
        val meta = async(start = CoroutineStart.LAZY) { coverMeta(type, coverTitleId(id)) }

        suspend fun first(
            known: String?,
            request: (String) -> ImageRequest,
            fromMeta: (com.fahadali.lumora.data.stremio.Meta) -> List<String?>,
        ): Pair<String, SuccessResult>? {
            val tried = HashSet<String>()
            if (known != null) {
                tried += known
                fetchCoverArt(request(known))?.let { r -> return known to r }
            }
            val m = meta.await() ?: return null
            for (u in fromMeta(m)) {
                if (u.isNullOrBlank() || !tried.add(u)) continue
                fetchCoverArt(request(u))?.let { r -> return u to r }
            }
            return null
        }

        val backdropJob = if (coverBackdropUrl != null) null else launch {
            // The title page's backdrop first (its addon's; TMDB's have no text on them). An episode
            // plays under its IMDb id, and MetaHub's picture for that can have the title printed on
            // it: with the logo over it, the name showed twice (R.J. Decker).
            val (art, result) = first(pageBackdrop(url) ?: TitleArt.backdrop(url), ::coverBackdropRequest) { m ->
                listOf(m.preview.background, m.imdbId?.let { TitleArt.backdrop(Stremio.key(type, it)) })
            } ?: return@launch
            if (coverArtKey != artKey) return@launch
            coverBackdropUrl = art
            showCoverBackdrop(result)
        }
        val logoJob = if (coverLogoUrl != null) null else launch {
            // The app's one logo decode (ArtPrefetch: bounded, one fetch per logo, kept in memory).
            val tried = HashSet<String>()
            suspend fun logoOf(u: String?): android.graphics.Bitmap? =
                if (u.isNullOrBlank() || !tried.add(u)) null
                else try {
                    com.fahadali.lumora.ui.common.ArtPrefetch.awaitLogo(this@PlayerActivity, u)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            val known = TitleArt.logo(url)
            var found = logoOf(known)?.let { known!! to it }
            if (found == null) {
                val m = meta.await() ?: return@launch
                for (u in listOf(m.preview.logo, m.imdbId?.let { TitleArt.logo(Stremio.key(type, it)) })) {
                    found = logoOf(u)?.let { u!! to it } ?: continue
                    break
                }
            }
            val (logo, bitmap) = found ?: return@launch
            if (coverArtKey != artKey) return@launch
            coverLogoUrl = logo
            overlays.cover.logo = bitmap.asImageBitmap()
        }
        backdropJob?.join()
        logoJob?.join()
        // MetaHub had both: the meta was never asked for. An unstarted lazy child would keep this job active.
        meta.cancel()
    }

    /**
     * An IPTV film's or episode's backdrop (R3-06, P63), first good art wins: the one its page
     * showed (TitleBackdrops, by the page's url), else its provider's (the film's or the show's
     * info; the show's is the Episodes panel's answer too). Screen-sized requests: providers' are
     * often TMDB originals. A download on the phone takes only what's cached, never the network.
     */
    private fun findXtreamCoverArt(ch: ChannelEntity, artKey: String): Job = lifecycleScope.launch {
        val pageId = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }?.detailsChannelId ?: return@launch
        val local = ch.url.startsWith("/") || ch.url.startsWith("file:") || ch.url.startsWith("content:") ||
            QueuePlay.localFile(queueMode, ch.url, pickedStreams[ch.url]) != null
        val page = try {
            repo.getChannel(pageId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return@launch
        val tried = HashSet<String>()

        suspend fun show(u: String?): Boolean {
            if (u.isNullOrBlank() || !tried.add(u) || coverArtKey != artKey) return false
            val request = coverBackdropRequest(u).let {
                if (local) it.newBuilder().networkCachePolicy(coil3.request.CachePolicy.DISABLED).build() else it
            }
            val result = fetchCoverArt(request) ?: return false
            if (coverArtKey != artKey) return true
            coverBackdropUrl = u
            showCoverBackdrop(result)
            return true
        }

        if (show(com.fahadali.lumora.data.stremio.TitleBackdrops.get(page.url))) return@launch
        if (local) return@launch
        val sid = page.streamId ?: return@launch
        val provider = when (page.kind) {
            Kind.SERIES -> xtreamSeriesInfo(sid)?.backdrop
            Kind.MOVIE -> xtreamVodInfo(sid)?.backdrop
            else -> null
        }
        show(provider)
    }

    /**
     * The backdrop the title's own page showed, when its addon sent one ([TitleBackdrops] keeps
     * every meta's). Null when this item has no page.
     */
    private suspend fun pageBackdrop(url: String): String? {
        val pageId = queueItems.firstOrNull { it.url == url }?.detailsChannelId ?: return null
        val page = repo.getChannel(pageId)?.url ?: return null
        return com.fahadali.lumora.data.stremio.TitleBackdrops.get(page)
    }

    /** One backdrop / logo, or null when it's missing (MetaHub 404s titles it has no art for). */
    private suspend fun fetchCoverArt(request: ImageRequest): SuccessResult? = try {
        imageLoader.execute(request) as? SuccessResult
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun coverMeta(type: String, id: String): com.fahadali.lumora.data.stremio.Meta? = try {
        stremioRepo.meta(type, id)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The backdrop is here: it takes over from the blurred poster (at once when it was in memory already). */
    private fun showCoverBackdrop(result: SuccessResult) {
        // Lumora: the backdrop is in Coil's cache now: the title's palette (when it wasn't known)
        // and the cover's field come from it, never from a fetch of their own.
        paletteFromCover()
        updateCoverField()
        val cover = overlays.cover
        // In memory already, or nobody sees the cover: no cross-fade. Else it fades in over the
        // poster, which leaves a little later from under it (the overlay's CoverArt).
        cover.backdropInstant = result.dataSource == coil3.decode.DataSource.MEMORY_CACHE || !cover.shown || !binding.root.isShown
        cover.backdrop = result.image.toBitmap().asImageBitmap()
    }

    /**
     * Once this item plays: the next one's logo, backdrop and poster into the image cache, so its
     * cover (the next episode, autoplay) comes up complete instead of waiting on the network.
     */
    private fun warmNextCover() {
        val at = index + 1
        val next = channels.getOrNull(at) ?: return
        if (!wantsCover(next, at) || warmedNext == next.url) return
        warmedNext = next.url
        // The same show (next episode): its cover keeps what's up (poster included) and looks again
        // for anything missing when it opens. Warming here would only repeat MetaHub's 404s.
        val artKey = artKeyOf(next, at) ?: return
        if (artKey == coverArtKey) return
        val loader = imageLoader
        // An IPTV title: its poster only (its backdrop is asked for when its cover opens).
        if (!next.url.startsWith("stremio:")) {
            coverPoster(next, at)?.let { loader.enqueue(ImageRequest.Builder(this).data(it).coverPosterShape().build()) }
            return
        }
        val logo = TitleArt.logo(next.url)
        val backdrop = TitleArt.backdrop(next.url)
        logo?.let { com.fahadali.lumora.ui.common.ArtPrefetch.logo(this, it) }
        backdrop?.let { loader.enqueue(coverBackdropRequest(it)) }
        coverPoster(next, at)?.let { loader.enqueue(ImageRequest.Builder(this).data(it).coverPosterShape().build()) }
        // Not keyed by IMDb (no MetaHub address): the addon meta's art instead.
        if (logo == null && backdrop == null) {
            val (type, id) = Stremio.parseKey(next.url) ?: return
            lifecycleScope.launch {
                val p = coverMeta(type, coverTitleId(id))?.preview ?: return@launch
                p.logo?.takeIf { it.isNotBlank() }?.let { com.fahadali.lumora.ui.common.ArtPrefetch.logo(this@PlayerActivity, it) }
                p.background?.takeIf { it.isNotBlank() }?.let { loader.enqueue(coverBackdropRequest(it)) }
            }
        }
    }

    private var ageJob: Job? = null
    /** The film it has been said for: once each. */
    private var ageFor: String? = null

    /** The picture is up: who the film is for ([PlayerOverlaysState.age]). Its addon's word for it first (series too), else the open data's (films only). */
    private fun sayAge() {
        val ch = current ?: return
        val url = ch.url
        if (url == ageFor || !isStremio) return
        ageFor = url
        ageJob?.cancel()
        overlays.age = null
        val (type, id) = Stremio.parseKey(url) ?: return
        ageJob = lifecycleScope.launch {
            val meta = stremioRepo.meta(type, if (type == Stremio.TYPE_SERIES) seriesIdOf(ch, id) else id, saved = true)
            val rating = com.fahadali.lumora.data.stremio.AgeRating.read(meta?.certification)
                ?: (if (type == Stremio.TYPE_MOVIE && id.startsWith("tt")) app.ageRatings.of(id) else null) ?: return@launch
            val kinds = meta?.preview?.genres.orEmpty().take(2).joinToString(" · ")
            // The loading cover may still be fading over the first picture.
            delay(700)
            if (current?.url != url) return@launch
            overlays.age = PlayerOverlaysState.AgeUi(if (rating.age == 0) rating.mark else "${rating.age}+", rating.mark, kinds)
            delay(6_500)
            overlays.age = null
        }
    }

    /** Down with the cover: [fade] once the stream is ready (the fill completes first), at once otherwise. */
    private fun hideLoadingCover(fade: Boolean) {
        if (coverFor == null) return
        coverFor = null
        coverMedia = false
        handler.removeCallbacks(coverTick)
        val cover = overlays.cover
        if (fade && cover.shown && binding.root.isShown) {
            // The fill completes, then the cover fades (300 ms, after 200 ms: the overlay's).
            cover.progress = 1f
            cover.fadeOut = true
            cover.shown = false
            return
        }
        cover.progress = 1f
        cover.fadeOut = false
        cover.shown = false
        // Still loading underneath (PiP): the plain spinner takes over.
        val state = player.playbackState
        showBuffering(!errorShown && (state == Player.STATE_IDLE || state == Player.STATE_BUFFERING))
    }

    /** Grows the logo's fill to [p]; never back. */
    private fun coverProgress(p: Float) {
        if (coverFor == null || p <= coverFill) return
        coverFill = p
        overlays.cover.progress = p
    }

    /** The stream is set: from here the fill follows the player's buffer. */
    private fun followCoverBuffering() {
        coverMedia = true
        coverBase = coverFill
        handler.removeCallbacks(coverTick)
        handler.postDelayed(coverTick, COVER_TICK_MS)
    }

    /** Fills towards "ready" as the player buffers: it starts playing at [START_BUFFER_MS] of video. */
    private val coverTick: Runnable = object : Runnable {
        override fun run() {
            if (coverFor == null) return
            if (player.playbackState == Player.STATE_BUFFERING) {
                val f = (player.totalBufferedDuration.toFloat() / START_BUFFER_MS).coerceIn(0f, 1f)
                // Up to 95%: READY completes it.
                if (f > 0f) coverProgress(coverBase + (0.95f - coverBase) * f)
            }
            handler.postDelayed(this, COVER_TICK_MS)
        }
    }

    /** Brightness / volume: a pill at the top while a finger drags (the overlay's), its icon, a slim bar and the value. */
    private fun showLevel(kind: PlayerOverlaysState.LevelKind, percent: Int) {
        overlays.indicator = null
        val level = PlayerOverlaysState.Level(kind, percent)
        if (overlays.level != level) overlays.level = level
        overlays.levelShown = true
        handler.removeCallbacks(hideIndicator)
    }

    /** The seek preview and the zap, in the centre (the overlay's). */
    private fun showIndicator(kind: PlayerOverlaysState.IndicatorKind, text: String, percent: Int?) {
        overlays.levelShown = false
        overlays.indicator = PlayerOverlaysState.Indicator(kind, text, percent)
        handler.removeCallbacks(hideIndicator)
    }

    // ── Gestures ────────────────────────────────────────────────────────────────

    override fun onSingleTap() = setControlsVisible(!controlsShown)

    private var tapX = 0f
    private var tapY = 0f
    /** Which way the last seeks went, how far they add up to and when (taps in a row: +10s, +20s…). */
    private var seekStreakForward: Boolean? = null
    private var seekStreakMs = 0L
    private var seekStreakAt = 0L

    override fun onTapAt(x: Float, y: Float) { tapX = x; tapY = y }

    // ── Up next (R1-03, P51): the card at the end of an episode in a queue ──

    private var upNextCard: UpNextCard? = null
    /** Created the first time an episode's end comes round, over everything in the player. */
    private val upNext: UpNextCard
        get() = upNextCard ?: UpNextCard(this).also { card ->
            upNextCard = card
            // Lumora: Play now and its countdown in the title's colours.
            card.setPalette(art)
            card.onPlayNow = { playNowFromCard() }
            card.onWatchCredits = { watchCredits() }
            val d = resources.displayMetrics.density
            (binding.root as android.widget.FrameLayout).addView(card, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM or android.view.Gravity.END,
            ).apply { bottomMargin = (UP_NEXT_MARGIN_DP * d).toInt(); marginEnd = (UP_NEXT_MARGIN_DP * d).toInt() })
        }
    /** The known-credits countdown, and the item it counts for. */
    private var upNextCountdown: PlayerCountdown? = null
    private var upNextCountdownFor: String? = null
    /** "Watch credits" was picked for this item: no card until the next one (autoplay still at its end). */
    private var creditsWatchedFor: String? = null
    /** Where the card was last lifted to (over the controls, or not). */
    private var upNextLift: Float? = null
    /** Series rows' posters (Hide spoilers before Android 12: the show's poster stands in for the still). */
    private val showPosters = HashMap<Long, String?>()

    /** The first episode not out yet after this queue's last (see expandStremioSeason, [lookUpNextAiring]). */
    private data class NextAiring(val season: Int, val episode: Int, val at: Long)
    private var nextAiring: NextAiring? = null
    /** The queue's last episode whose next one was looked up. */
    private var nextAiringFor: String? = null

    /**
     * The queue's last episode is on (from the show's page, say, up to its newest episode): if the
     * one after it hasn't aired yet, when it comes out, for [finishAtEnd]. A resumed episode's
     * queue finds that out as it's built (expandStremioSeason).
     */
    private fun lookUpNextAiring(ch: ChannelEntity) {
        if (!queueMode || shuffled || index != channels.lastIndex || queueItems.size < 2 || nextAiring != null || nextAiringFor == ch.url) return
        val (type, videoId) = Stremio.parseKey(ch.url) ?: return
        if (type != Stremio.TYPE_SERIES) return
        val detailsId = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }?.detailsChannelId ?: return
        nextAiringFor = ch.url
        lifecycleScope.launch {
            val found = try {
                val seriesId = repo.getChannel(detailsId)?.url?.let { Stremio.parseKey(it)?.second }
                val meta = seriesId?.let { stremioRepo.meta(Stremio.TYPE_SERIES, it) }
                val v = meta?.videos?.firstOrNull { it.id == videoId }
                if (meta == null || v == null) null else {
                    val whole = com.fahadali.lumora.data.EpisodeOrder.whole(meta.videos.groupBy { it.season }, v.season) { it.episode }
                    // Only the very next one: an aired one after it means the queue was shorter than the show.
                    whole.getOrNull(whole.indexOf(v).takeIf { it >= 0 }?.plus(1) ?: -1)?.let { e ->
                        com.fahadali.lumora.data.AirDates.parse(e.released)
                            ?.takeIf { com.fahadali.lumora.data.AirDates.upcoming(it) }
                            ?.let { NextAiring(e.season, e.episode, it) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (found != null && current?.url == ch.url) nextAiring = found
        }
    }
    /** The film playing was told about its scene after the credits (once). */
    private var sceneNoticeFor: String? = null

    /**
     * This item's credits, when they're known (AniSkip, IntroDB) and believable: starting in its
     * last 30% (one crowd-sourced time is all some titles have). Null: not known.
     */
    private fun knownCredits(dur: Long = player.duration): com.fahadali.lumora.data.SkipSegments.Segment? {
        if (dur <= 0) return null
        return skipsHere().firstOrNull {
            it.type == com.fahadali.lumora.data.SkipSegments.Type.CREDITS && it.startMs < dur && it.startMs >= dur * CREDITS_FROM
        }
    }

    /**
     * The Up next card, once a second. Known credits: it comes at their start (for an episode with a
     * scene in or after them, once that's over) and counts [UP_NEXT_COUNTDOWN_MS] down to the next
     * episode. Only guessed (the last ~3.5%): offered as before, counting down over the last
     * [NEXT_COUNTDOWN_S] seconds, and the next one starts at the end, never early on a guess. The
     * countdown waits while paused, under a panel, locked or in a window, stops in onStop, and never
     * runs on Bedtime's last episode (no card at all) or with autoplay off (no countdown).
     */
    private fun upNextTick() {
        val ch = current
        val dur = player.duration
        val pos = player.currentPosition
        val credits = knownCredits(dur)
        sceneNoticeTick(ch, credits, pos)
        val at: Long? = when {
            dur <= 0 -> null
            credits != null -> maxOf(
                credits.startMs,
                skipsHere().filter { it.type == com.fahadali.lumora.data.SkipSegments.Type.POST_CREDITS && it.endMs > credits.startMs }
                    .maxOfOrNull { it.endMs } ?: 0L,
            )
            else -> dur - (dur * 0.035).toLong().coerceIn(NEXT_OFFER_MIN_MS, NEXT_OFFER_MAX_MS)
        }
        val left = if (dur > 0) dur - pos else Long.MAX_VALUE
        val panel = sheet.isOpen || (::drawer.isInitialized && drawer.isOpen)
        // Not over the loading cover or before this item's stream is in (the player still holds the
        // one before's timeline), a panel (it sat on the Sources list), a lock, a window, the error
        // card, an error clip or "Still watching?".
        val show = ch != null && queueMode && index < channels.lastIndex && !bedtime.onLastEpisode &&
            at != null && pos >= at && left > 0 && player.playbackState != Player.STATE_ENDED &&
            sourceSetFor == ch.url && coverFor == null && !isInPip() && !panel && !locked &&
            !errorShown && stillWatchingFor == null && creditsWatchedFor != ch.url && !playingErrorClip()
        if (ch == null || !show) {
            hideUpNext()
            // Back before the credits, another item, or Watch credits: it counts from the start next time.
            if (ch == null || upNextCountdownFor != ch.url || at == null || pos < at || creditsWatchedFor == ch.url) cancelUpNextCountdown()
            else upNextCountdown?.pause()
            return
        }
        val card = upNext
        bindUpNext(card, index + 1)
        placeUpNext()
        if (!card.showing) {
            card.show()
            updateActions() // its Next pill steps aside
        }
        // Its source, found ahead so it starts at once.
        preloadNext()
        val now = System.currentTimeMillis()
        val counting = player.isPlaying && bedtimeFade == null && !bedtime.due(now)
        when {
            // Autoplay off: offered, never counted (the end stays as it was: an open question for Fahad).
            !settings.autoplayNext -> {
                cancelUpNextCountdown()
                card.hold(1f)
            }
            credits != null -> {
                val cd = upNextCountdown?.takeIf { upNextCountdownFor == ch.url } ?: run {
                    upNextCountdown?.cancel()
                    val url = ch.url
                    PlayerCountdown(handler, UP_NEXT_COUNTDOWN_MS) { upNextCountdownDone(url) }.also {
                        upNextCountdown = it
                        upNextCountdownFor = url
                    }
                }
                if (counting) {
                    cd.run()
                    card.sweep(cd.fraction(), cd.left())
                } else {
                    cd.pause()
                    card.hold(cd.fraction())
                }
            }
            left <= NEXT_COUNTDOWN_S * 1000L -> {
                // Guessed: the last seconds fill up to the end, where it moves on by itself.
                val f = 1f - left.toFloat() / (NEXT_COUNTDOWN_S * 1000L)
                val speed = player.playbackParameters.speed.takeIf { it > 0f } ?: 1f
                if (player.isPlaying) card.sweep(f, (left / speed).toLong()) else card.hold(f)
            }
            else -> card.hold(1f)
        }
    }

    /** What the card offers: queue item [at]'s still (blurred under Hide spoilers), "Up next · S1 E4", its name. */
    private fun bindUpNext(card: UpNextCard, at: Int) {
        val next = channels.getOrNull(at) ?: return
        val item = queueItems.getOrNull(at)?.takeIf { it.url == next.url }
        val still = item?.poster ?: next.logo?.takeIf { it.isNotBlank() }
        // Hide spoilers (Settings > Playback): an unwatched episode keeps its still to itself, blurred
        // on Android 12+; before that the show's poster stands in (nothing until it's known).
        val secret = settings.hideSpoilers && !app.watchedFor(owner(next)).isWatched(next.url)
        val blur = secret && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val image = if (secret && !blur) showPoster(item?.detailsChannelId) else still
        val numbers = episodeNumbers(next.url, item)
        val label = numbers?.let { (season, episode) -> getString(R.string.r1_player_up_next_at, episodeLabel(season, episode)) }
            ?: getString(R.string.up_next)
        card.bind(next.url, image, blur, label, episodeTitle(item?.title ?: next.name))
    }

    /** A series row's poster, looked up once (null until it's in). */
    private fun showPoster(detailsId: Long?): String? {
        if (detailsId == null) return null
        if (detailsId in showPosters) return showPosters[detailsId]
        showPosters[detailsId] = null
        lifecycleScope.launch {
            showPosters[detailsId] = try {
                repo.getChannel(detailsId)?.logo?.takeIf { it.isNotBlank() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        return null
    }

    /**
     * An episode's season and number: from its Stremio id ("tt…:1:4", "tmdb:1399:1:4"; anime ids
     * like "kitsu:1234:5" have no season), else Xtream's "4. Title" under "Show · Season 1".
     */
    private fun episodeNumbers(url: String, item: QueueItem?): Pair<Int?, Int>? =
        PlayerRules.episodeNumbers(url, item?.title, item?.subtitle)

    /** "S1 E4", or "E4" with no season known. */
    private fun episodeLabel(season: Int?, episode: Int): String =
        if (season != null) getString(R.string.r1_player_episode_se, season, episode) else getString(R.string.r1_player_episode_e, episode)

    /** "4. Pilot" (a queued episode's name) -> "Pilot". */
    private fun episodeTitle(name: String): String = PlayerRules.episodeTitle(name)

    /**
     * The card's spot: the bottom end of the picture (the root's padding is the tabletop split, so
     * the padded size is what there is), beside the centre controls, and lifted over the seek bar
     * and pills while the controls are up (like the banner). No still when that leaves no room.
     */
    private fun placeUpNext() {
        val card = upNextCard ?: return
        val root = binding.root
        if (root.width == 0 || root.height == 0) return
        val d = resources.displayMetrics.density
        val w = root.width - root.paddingLeft - root.paddingRight
        val h = root.height - root.paddingTop - root.paddingBottom
        val cut = ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.displayCutout())
        val margin = (UP_NEXT_MARGIN_DP * d).toInt()
        val end = margin + maxOf(cut?.left ?: 0, cut?.right ?: 0)
        // Beside the centre row (back / play / forward), never over it; on a narrow window, the full width.
        val beside = (w - CENTRE_ROW_DP * d) / 2f - end - 12 * d
        val most = UpNextCard.DEFAULT_W_DP * d
        val width = if (beside >= UP_NEXT_MIN_W_DP * d) minOf(most, beside) else minOf(most, (w - 2f * end).coerceAtLeast(0f))
        card.setCardWidth(width.toInt())
        val lp = card.layoutParams as android.widget.FrameLayout.LayoutParams
        if (lp.marginEnd != end || lp.bottomMargin != margin) {
            lp.marginEnd = end
            lp.bottomMargin = margin
            card.layoutParams = lp
        }
        val up = overlaysForControls && controlsShown
        val lift = if (up) -(bottomAreaHeight() + 8 * d - margin).coerceAtLeast(0f) else 0f
        // Between the bars when they're up (the top bar's buttons sit at the end too).
        val room = if (up) h + lift - margin - controlsUi.topBarBottomPx - 8 * d else h - 2f * margin
        card.setCompact(room < UP_NEXT_FULL_H_DP * d)
        if (upNextLift != lift) {
            upNextLift = lift
            if (card.isShown) card.animate().translationY(lift).setDuration(com.fahadali.lumora.ui.main.SectionMotion.DURATION_MS)
                .setInterpolator(com.fahadali.lumora.ui.main.SectionMotion.SPATIAL).start()
            else card.translationY = lift
        }
    }

    private fun hideUpNext() {
        val card = upNextCard ?: return
        if (!card.showing) return
        card.hide()
        upNextCountdown?.pause()
        updateActions() // the Next pill is back
    }

    private fun cancelUpNextCountdown() {
        upNextCountdown?.cancel()
        upNextCountdown = null
        upNextCountdownFor = null
    }

    /** "Play now": this one is over (its credits roll), the next one starts. One of Bedtime's episodes. */
    private fun playNowFromCard() {
        if (current == null || index >= channels.lastIndex) return
        cancelUpNextCountdown()
        upNextCard?.hide()
        if (bedtime.episodeEnded()) {
            goodnight()
            return
        }
        zap(1)
    }

    /** "Watch credits": no card or countdown for this one; autoplay still moves on at its end. */
    private fun watchCredits() {
        creditsWatchedFor = current?.url
        cancelUpNextCountdown()
        hideUpNext()
    }

    /** The countdown ran out at the credits: over, with nobody touching it (like an end). */
    private fun upNextCountdownDone(url: String) {
        upNextCountdown = null
        upNextCountdownFor = null
        // Never from the background (onStop stops it anyway).
        if (current?.url != url || isFinishing || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        upNextCard?.hide(animate = false)
        rollOn(ended = false)
    }

    /**
     * An episode is over by itself: played to its end ([ended]), or the Up next countdown ran out at
     * its credits. Bedtime first, then "Still watching?" (the third such end in a row, or 90 minutes
     * without a touch), then the next one. At the end of the queue (or with autoplay off) the player
     * closes as before, first saying when the next episode comes out if it hasn't aired yet.
     */
    private fun rollOn(ended: Boolean) {
        val ch = current ?: return
        cancelUpNextCountdown()
        val before = endedUntouched.size
        // Played on with nobody touching: unwatched again if it turns out to be a doze.
        if (ch.url !in endedUntouched) endedUntouched += ch.url
        when {
            bedtime.episodeEnded() -> goodnight()
            index < channels.lastIndex && settings.autoplayNext -> if (stillWatchingDue(before)) showStillWatching() else zap(1)
            ended -> {
                rememberDoze()
                finishAtEnd()
            }
            // The countdown never runs without a next one and autoplay: its end plays out as usual.
            else -> Unit
        }
    }

    /** The queue is done: closes, saying first when the next episode comes out when it isn't out yet. */
    private fun finishAtEnd() {
        // A film (or a show's last episode out) with its post-play card: it stays on the card a while.
        if (holdForPostPlay()) return
        val airing = nextAiring?.takeIf { index == channels.lastIndex && it.at > System.currentTimeMillis() }
        if (airing == null || isInPip()) {
            finish()
            return
        }
        val day = android.text.format.DateUtils.formatDateTime(
            this, airing.at,
            android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY or
                android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
        )
        showBanner(getString(R.string.r1_player_comes_out, episodeLabel(airing.season, airing.episode), day), long = true)
        // Long enough to read; not if it was started again meanwhile.
        handler.postDelayed({ if (!isFinishing && player.playbackState == Player.STATE_ENDED) finish() }, COMES_OUT_SHOWN_MS)
    }

    /** A film with a scene after (or in) its credits: said once, as they start (P50). */
    private fun sceneNoticeTick(ch: ChannelEntity?, credits: com.fahadali.lumora.data.SkipSegments.Segment?, pos: Long) {
        if (ch == null || credits == null || sceneNoticeFor == ch.url) return
        if (Stremio.parseKey(ch.url)?.first != Stremio.TYPE_MOVIE) return
        if (skipsHere().none { it.type == com.fahadali.lumora.data.SkipSegments.Type.POST_CREDITS && it.endMs > credits.startMs }) return
        if (pos < credits.startMs || pos > credits.startMs + SCENE_NOTICE_WINDOW_MS) return
        if (coverFor != null || isInPip() || !player.isPlaying || sourceSetFor != ch.url) return
        sceneNoticeFor = ch.url
        showBanner(getString(R.string.r1_player_scene_after_credits), long = true)
    }

    // ── Post-play (R2-08, P59): "Because you watched" at a film's credits ──

    private var postPlayCard: PostPlayCard? = null
    /** Created the first time a film's credits come round, over everything in the player. */
    private val postPlay: PostPlayCard
        get() = postPlayCard ?: PostPlayCard(this).also { card ->
            postPlayCard = card
            card.setPalette(art)
            card.onClose = { closePostPlay() }
            card.onBack = { backToDetails() }
            card.onPick = { i, v -> openPostPlayPick(i, v) }
            card.onRate = { r -> current?.let { ch -> rateKey(ch)?.let { com.fahadali.lumora.data.taste.TasteStore.of(this).rate(owner(ch), it, r); app.trackers.rated(owner(ch), it, r) } } }
            (binding.root as android.widget.FrameLayout).addView(card, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL,
            ))
        }
    /** The item the picks were asked for (once, when its card was first due) and what came back (null: still asking). */
    private var postPlayFor: String? = null
    private var postPlayPicks: List<com.fahadali.lumora.data.stremio.MetaPreview>? = null
    private var postPlayJob: Job? = null
    private var postPlayAskedAt = 0L
    /** What the card was last given (the same again rebinds nothing). */
    private var postPlayBound: Pair<String, List<com.fahadali.lumora.data.stremio.MetaPreview>?>? = null
    /** × was tapped for this item: no card for it again. */
    private var postPlayDismissedFor: String? = null
    /** It ended with the card due: the player stays on the card a while (nothing autoplays), then closes. */
    private var postPlayHolding = false
    private val postPlayDone = Runnable {
        if (postPlayHolding && !isFinishing) {
            postPlayHolding = false
            finish()
        }
    }

    /**
     * A Stremio film, or a show's last episode in its queue: nothing plays after it. (A lone episode
     * whose season never came in isn't taken for the last one, unless its next one is known to be
     * still to come.)
     */
    private fun postPlayWanted(ch: ChannelEntity): Boolean {
        val type = Stremio.parseKey(ch.url)?.first ?: return false
        if (queueMode && index < channels.lastIndex) return false
        return when (type) {
            Stremio.TYPE_MOVIE -> true
            Stremio.TYPE_SERIES -> queueMode && (channels.size > 1 || nextAiring != null)
            else -> false
        }
    }

    /**
     * When the card is due: the credits' start the Up next card uses (IntroDB / AniSkip, else the
     * last ~3.5%), and with a scene after them, once that's over (the notice about it has shown by
     * then: sceneNoticeTick runs first, at the credits' start).
     */
    private fun postPlayAt(dur: Long): Long {
        val credits = knownCredits(dur)
            ?: return dur - (dur * 0.035).toLong().coerceIn(NEXT_OFFER_MIN_MS, NEXT_OFFER_MAX_MS)
        val scene = skipsHere().filter { it.type == com.fahadali.lumora.data.SkipSegments.Type.POST_CREDITS && it.endMs > credits.startMs }
            .maxOfOrNull { it.endMs }
        return maxOf(credits.startMs, scene ?: 0L)
    }

    /**
     * Once a second, and at the end: the card when it's due and nothing's in its way (the loading
     * cover, a panel, the lock, a window, the error card, an error clip, "Still watching?"). Its
     * picks are asked for the first time it's due; it gives them a moment so it doesn't grow under
     * the eye, then shows with the shimmer until they're in.
     */
    private fun postPlayTick() {
        val ch = current
        val ended = player.playbackState == Player.STATE_ENDED
        // Played on (back from the end): the wait at the end is off.
        if (postPlayHolding && !ended) {
            postPlayHolding = false
            handler.removeCallbacks(postPlayDone)
        }
        if (ch == null || !postPlayWanted(ch)) {
            hidePostPlay()
            return
        }
        val dur = player.duration
        val due = dur > 0 && (ended || player.currentPosition >= postPlayAt(dur))
        val panel = sheet.isOpen || (::drawer.isInitialized && drawer.isOpen)
        val show = due && sourceSetFor == ch.url && coverFor == null && !isInPip() && !panel && !locked &&
            !errorShown && stillWatchingFor == null && recapFor == null && overlays.tonight == null &&
            postPlayDismissedFor != ch.url && !playingErrorClip()
        if (!show) {
            hidePostPlay()
            return
        }
        loadPostPlay(ch)
        val picks = postPlayPicks
        if (picks == null && !ended && android.os.SystemClock.uptimeMillis() - postPlayAskedAt < POST_PLAY_WAIT_MS) return
        val card = postPlay
        bindPostPlay(card, ch, picks)
        // The controls are up (or there's no room): out of their way until they go.
        if (!placePostPlay()) {
            hidePostPlay()
            return
        }
        if (!card.showing) card.show()
    }

    /** The picks for [ch], asked for once, off the main thread (the engine's saved row first). */
    private fun loadPostPlay(ch: ChannelEntity) {
        if (postPlayFor == ch.url) return
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        postPlayFor = ch.url
        postPlayPicks = null
        postPlayBound = null
        postPlayAskedAt = android.os.SystemClock.uptimeMillis()
        val url = ch.url
        val profile = owner(ch)
        val titleId = coverTitleId(id)
        postPlayJob?.cancel()
        postPlayJob = lifecycleScope.launch {
            val found = try {
                relatedPicks(profile, type, titleId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (postPlayFor != url) return@launch
            // Nothing came back (offline, nothing related): the card has only "Back to details".
            postPlayPicks = found.orEmpty()
            if (postPlayCard?.showing == true || player.playbackState == Player.STATE_ENDED) postPlayTick()
        }
    }

    /**
     * Six titles like this one ([com.fahadali.lumora.data.stremio.Related]: the addon's own similar
     * list first, else the content-ranked fallback), minus what this profile watched or is watching:
     * the row kept from an earlier visit when it still has six, else asked for with the title's meta.
     * Null when nothing answered.
     */
    private suspend fun relatedPicks(profile: Long, type: String, titleId: String): List<com.fahadali.lumora.data.stremio.MetaPreview>? {
        val engine = com.fahadali.lumora.data.stremio.Related.engine(app, profile)
        val exclude = com.fahadali.lumora.data.stremio.Related.defaultExclude(app, profile)
        val seedKey = Stremio.key(type, titleId)
        fun usable(m: com.fahadali.lumora.data.stremio.MetaPreview): Boolean {
            val key = Stremio.key(m.type, m.id)
            val imdb = m.imdbId?.let { Stremio.key(m.type, it) }
            return key != seedKey && key !in exclude && imdb != seedKey && (imdb == null || imdb !in exclude)
        }
        val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { engine.cached(seedKey) }?.filter(::usable)
        if (saved != null && saved.size >= PostPlayLayout.PICKS) return saved.take(PostPlayLayout.PICKS)
        val meta = app.stremioFor(profile).meta(type, titleId, saved = true) ?: return saved?.take(PostPlayLayout.PICKS)
        val fresh = engine.forTitle(meta, exclude, PostPlayLayout.PICKS, app.isMetered())
        return (fresh ?: saved)?.filter(::usable)?.take(PostPlayLayout.PICKS)
    }

    /** "Because you watched <Title>" (a show's last episode: the show, and when its next one comes out). */
    /** What a rating is kept under: the film, or the episode's show. */
    private fun rateKey(ch: ChannelEntity): String? = com.fahadali.lumora.data.stremio.Related.titleKey(ch.url)

    private fun bindPostPlay(card: PostPlayCard, ch: ChannelEntity, picks: List<com.fahadali.lumora.data.stremio.MetaPreview>?) {
        val bound = ch.url to picks
        if (postPlayBound?.first == bound.first && postPlayBound?.second === picks) return
        postPlayBound = bound
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        val episode = Stremio.parseKey(ch.url)?.first == Stremio.TYPE_SERIES
        val show = item?.subtitle?.takeIf { episode && " · " in it }?.substringBeforeLast(" · ")?.takeIf { it.isNotBlank() }
        val note = nextAiring?.takeIf { episode && it.at > System.currentTimeMillis() }?.let { a ->
            val day = android.text.format.DateUtils.formatDateTime(
                this, a.at,
                android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY or
                    android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
            )
            getString(R.string.r2p_card_comes_out, getString(R.string.r2p_episode_se, a.season, a.episode), day)
        }
        card.bind(com.fahadali.lumora.ui.common.Titles.clean(show ?: ch.name), note)
        card.setRating(rateKey(ch)?.let { com.fahadali.lumora.data.taste.TasteStore.of(this).rating(owner(ch), it) })
        if (picks == null) {
            card.loading()
            return
        }
        val ticks = app.watchedFor(owner(ch))
        card.setPicks(picks.map { m ->
            val key = Stremio.key(m.type, m.id)
            PostPlayCard.Pick(key, com.fahadali.lumora.ui.common.Titles.clean(m.name), m.poster, m.imdbRating, ticks.isWatched(key))
        })
    }

    /**
     * The card's size and spot: the bottom of the picture (the root's padding is the tabletop
     * split, so it sits in the picture half). False while the controls are up: it would sit on the
     * play button and the seek bar, so it steps out of their way and comes back when they go (a tap
     * to see the time mustn't be a tap on a poster). False too when there's no room for its posters.
     */
    private fun placePostPlay(): Boolean {
        val card = postPlayCard ?: return false
        val root = binding.root
        if (root.width == 0 || root.height == 0) return false
        if (overlaysForControls && controlsShown) return false
        val d = resources.displayMetrics.density
        val w = root.width - root.paddingLeft - root.paddingRight
        val h = root.height - root.paddingTop - root.paddingBottom
        val cut = ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.displayCutout())
        val side = maxOf(cut?.left ?: 0, cut?.right ?: 0)
        val margin = (POST_PLAY_MARGIN_DP * d).toInt()
        if (!card.fit(w - 2 * (margin + side), h - 2 * margin)) return false
        val lp = card.layoutParams as android.widget.FrameLayout.LayoutParams
        if (lp.bottomMargin != margin) {
            lp.bottomMargin = margin
            card.layoutParams = lp
        }
        return true
    }

    private fun hidePostPlay(animate: Boolean = true) {
        val card = postPlayCard ?: return
        if (card.showing || !animate) card.hide(animate)
    }

    /** Another item plays: the card, its wait at the end and (another title) its picks go. */
    private fun endPostPlay() {
        postPlayCard?.hide(animate = false)
        handler.removeCallbacks(postPlayDone)
        postPlayHolding = false
        if (postPlayFor != null && postPlayFor != current?.url) {
            postPlayJob?.cancel()
            postPlayJob = null
            postPlayFor = null
            postPlayPicks = null
            postPlayBound = null
            postPlayCard?.clear()
        }
    }

    /**
     * It ended (a film, a show's last episode out) with its card due: the player stays on the card
     * for a while instead of closing (a touch gives it longer). Not after a doze, nor in a window.
     */
    private fun holdForPostPlay(): Boolean {
        val ch = current ?: return false
        if (!postPlayWanted(ch) || postPlayDismissedFor == ch.url || isInPip() || isFinishing) return false
        if (dozing || dozeApplies() || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return false
        postPlayHolding = true
        handler.removeCallbacks(postPlayDone)
        handler.postDelayed(postPlayDone, POST_PLAY_HOLD_MS)
        postPlayTick()
        return true
    }

    /** ×: no card for this item again; at the end already, it ends as it always did. */
    private fun closePostPlay() {
        val ch = current ?: return
        postPlayDismissedFor = ch.url
        hidePostPlay()
        if (postPlayHolding || player.playbackState == Player.STATE_ENDED) {
            postPlayHolding = false
            handler.removeCallbacks(postPlayDone)
            finishAtEnd()
        }
    }

    /**
     * "Back to details": this title's page. The one under the player is brought back (made again,
     * for this title, whatever it showed); with none (from Home, Continue watching) a new one.
     */
    private fun backToDetails() {
        val ch = current ?: return
        val key = Stremio.parseKey(ch.url)
        if (key == null) {
            finish()
            return
        }
        val (type, id) = key
        val item = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }
        val episode = type == Stremio.TYPE_SERIES
        val name = item?.subtitle?.takeIf { episode && " · " in it }?.substringBeforeLast(" · ")?.takeIf { it.isNotBlank() } ?: ch.name
        val page = ChannelEntity(
            id = item?.detailsChannelId ?: -1L, playlistId = owner(ch), position = 0,
            name = com.fahadali.lumora.ui.common.Titles.clean(name), groupTitle = "",
            url = Stremio.key(type, coverTitleId(id)), kind = if (episode) Kind.SERIES else Kind.MOVIE,
            // An episode's picture is its still: the page finds the show's own.
            logo = if (episode) null else item?.poster ?: ch.logo,
        )
        postPlayHolding = false
        handler.removeCallbacks(postPlayDone)
        startActivity(com.fahadali.lumora.ui.details.DetailsActivity.intent(this, page).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    /** A poster: the player closes and that title's page opens (its meta warm-up starts there). Nothing autoplays. */
    private fun openPostPlayPick(i: Int, v: View) {
        val m = postPlayPicks?.getOrNull(i) ?: return
        val ch = current ?: return
        postPlayHolding = false
        handler.removeCallbacks(postPlayDone)
        com.fahadali.lumora.ui.common.Navigator.from(v).open(this, m.toTransientRow(owner(ch), i))
        finish()
    }

    // ── Skip intro / recap ──

    /** This title's segments (IntroDB, AniSkip), for [skipsFor]. */
    private var skips: List<com.fahadali.lumora.data.SkipSegments.Segment> = emptyList()
    private var skipsFor: String? = null
    private var skipJob: kotlinx.coroutines.Job? = null
    /** Segments already skipped by themselves (Skip intros automatically): once each. */
    private val autoSkipped = HashSet<Long>()

    /** This item's segments, fitted to the stream playing (times past its end are another cut's). */
    private fun skipsHere() =
        if (skipsFor == current?.url) com.fahadali.lumora.data.SkipSegments.fit(ChapterSkips.over(skips, chapterSkips()), player.duration) else emptyList()

    /** The file's own ([ChapterSkips]), worked out once per film: asked for on every tick. */
    private fun chapterSkips(): List<com.fahadali.lumora.data.SkipSegments.Segment> {
        val dur = player.duration
        if (chapters.isEmpty() || dur <= 0) return emptyList()
        ownSkips?.takeIf { it.first === chapters && it.second == dur }?.let { return it.third }
        val movie = current?.url?.let { Stremio.parseKey(it)?.first } == Stremio.TYPE_MOVIE
        return ChapterSkips.of(chapters, dur, movie).also { ownSkips = Triple(chapters, dur, it) }
    }

    private var ownSkips: Triple<List<Chapter>, Long, List<com.fahadali.lumora.data.SkipSegments.Segment>>? = null

    /**
     * A Stremio episode or film from its id: where its intro, recap, credits and a scene after them
     * are (IntroDB for IMDb ids, AniSkip for anime; R1-03 added films and every show).
     */
    private fun loadSkips() {
        val ch = current ?: return
        if (skipsFor == ch.url || ch.kind == Kind.LIVE) return
        val (type, id) = Stremio.parseKey(ch.url) ?: return
        if (type != Stremio.TYPE_SERIES && type != Stremio.TYPE_MOVIE) return
        skipsFor = ch.url
        skips = emptyList()
        autoSkipped.clear()
        val length = player.duration.takeIf { it > 0 } ?: 0L
        skipJob?.cancel()
        skipJob = lifecycleScope.launch {
            val found = try {
                app.skips.forTitle(id, length, movie = type == Stremio.TYPE_MOVIE)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (skipsFor == ch.url) skips = found
        }
    }

    /** What the pill at the bottom end offers: skip a known segment, or start a resumed title over (P62). */
    private sealed interface PillAction {
        data class Skip(val endMs: Long) : PillAction
        data object StartOver : PillAction
    }

    private var pillAction: PillAction? = null

    /** The pill is up (or coming); false while it goes (a tap then does nothing). */
    private var pillShown = false

    /**
     * The pill at the bottom end (M3E: a tonal button in the controls overlay): "Skip intro" / "Skip
     * recap", or "Resumed at 42:10 · Start over" (R3-06, P62). One at a time, in one place; an intro
     * or recap wins when the two meet. The overlay lifts it over the seek row while the controls are
     * up. [lead]: said quietly before the [action] ("Resumed at 42:10"); read out as [description].
     */
    private fun showPill(action: PillAction, lead: String?, actionText: String, description: String) {
        pillAction = action
        val now = controlsUi.pill
        if (now == null || now.lead != lead || now.action != actionText || now.description != description) {
            controlsUi.pill = PlayerControlsState.Pill(lead, actionText, action == PillAction.StartOver, description)
        }
        if (pillShown) return
        pillShown = true
        controlsUi.pillShown = true
    }

    private fun hideSkipPill() {
        if (!pillShown) return
        pillShown = false
        controlsUi.pillShown = false
    }

    /**
     * Inside a known intro or recap: "Skip intro" / "Skip recap" (or skipped at once, Settings ›
     * Playback › Skip intros automatically). Else, a title that resumed by itself: "Resumed at 42:10 ·
     * Start over" (P62). Not in PiP, over the loading cover, a panel, the lock, the Up next card or
     * "Still watching?".
     */
    private fun skipTick() {
        val pos = player.currentPosition
        val seg = skipsHere().firstOrNull {
            (it.type == com.fahadali.lumora.data.SkipSegments.Type.INTRO || it.type == com.fahadali.lumora.data.SkipSegments.Type.RECAP) &&
                pos >= it.startMs && pos < it.endMs - 1000
        }
        val panel = sheet.isOpen || (::drawer.isInitialized && drawer.isOpen)
        // Never in the Up next card's spot while it's up (one thing at the bottom end at a time).
        val blocked = isInPip() || coverFor != null || panel || locked || upNextCard?.showing == true || stillWatchingFor != null
        if (seg != null && !blocked) {
            // An intro or recap wins the spot (P62): the title's first moments are its, so
            // "Start over" isn't offered after it either (it would come a minute late).
            if (resumeOffer != null) endResumeOffer()
            if (!player.isPlaying) {
                hideSkipPill()
                return
            }
            val auto = settings.prefs.getBoolean(KEY_SKIP_AUTO, false)
            if (auto && seg.startMs !in autoSkipped && pos < seg.startMs + AUTO_SKIP_WINDOW_MS) {
                autoSkipped += seg.startMs
                player.seekTo(seg.endMs)
                showBanner(getString(if (seg.type == com.fahadali.lumora.data.SkipSegments.Type.RECAP) R.string.recap_skipped else R.string.intro_skipped))
                hideSkipPill()
                return
            }
            val label = getString(if (seg.type == com.fahadali.lumora.data.SkipSegments.Type.RECAP) R.string.skip_recap else R.string.skip_intro)
            showPill(PillAction.Skip(seg.endMs), null, label, label)
            return
        }
        if (startOverTick(blocked)) return
        hideSkipPill()
    }

    // ── "Resumed at 42:10 · Start over" (R3-06, P62) ──

    /** A title resumed by itself at [atMs] (after SmartResume's step back): the pill offers its start. */
    private class ResumeOffer(val url: String, val atMs: Long) {
        /** When it first showed (uptime ms); 0: not yet (the 6 s count from there). */
        var shownAt = 0L
    }

    private var resumeOffer: ResumeOffer? = null
    /** The item whose start was looked at: a retry or another source for it is no new resume. */
    private var resumeOfferedFor: String? = null
    private val endStartOverNow = Runnable { endResumeOffer() }

    /**
     * The pill for [resumeOffer], once the title is on screen (its first frame, its own stream, no
     * card or error over it) and nothing is in its way ([blocked], PiP, the lock, an error clip); for
     * [PlayerRules.START_OVER_SHOWN_MS] from when it first shows. True while it shows.
     */
    private fun startOverTick(blocked: Boolean): Boolean {
        val offer = resumeOffer ?: return false
        val ch = current
        if (ch == null || offer.url != ch.url) {
            endResumeOffer()
            return false
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (offer.shownAt > 0 && now - offer.shownAt >= PlayerRules.START_OVER_SHOWN_MS) {
            endResumeOffer()
            return false
        }
        val onScreen = firstFrameShown && sourceSetFor == ch.url && !errorShown && !holdsStart(ch.url) &&
            recapFor == null && overlays.tonight == null && postPlayCard?.showing != true
        val cardsInWay = !onScreen
        if (!PlayerRules.showsStartOver(isInPip(), locked, playingErrorClip(), blocked || cardsInWay)) return false
        if (offer.shownAt == 0L) {
            offer.shownAt = now
            handler.removeCallbacks(endStartOverNow)
            handler.postDelayed(endStartOverNow, PlayerRules.START_OVER_SHOWN_MS)
        }
        val at = formatTime(offer.atMs)
        showPill(PillAction.StartOver, getString(R.string.r3p_resumed_at, at), getString(R.string.start_over), getString(R.string.r3p_resumed_desc, at))
        return true
    }

    /** The offer is over (its time is up, a seek, another item, a panel, an error): the pill goes. */
    private fun endResumeOffer() {
        resumeOffer = null
        handler.removeCallbacks(endStartOverNow)
        if (pillAction == PillAction.StartOver) hideSkipPill()
    }

    /** "Start over" tapped: from the very start (a user's choice: it seeks, it never starts playback). */
    private fun startOverFromPill() {
        endResumeOffer()
        player.seekTo(0)
        showBanner(getString(R.string.from_start))
    }

    /** Sources found ahead for the next episodes, and when (see resolveStremio). */
    private val preloadedAt = HashMap<String, Long>()
    private val preloadedUrls = HashSet<String>()
    private var preloadJob: kotlinx.coroutines.Job? = null

    /**
     * While this episode's credits roll: the next one's source, so it starts at once (it waited
     * for the slowest addon after the end). The same addon as now where it has the episode; never
     * the torrent engine early.
     */
    private fun preloadNext() {
        if (preloadJob?.isActive == true) return
        val next = channels.getOrNull(index + 1) ?: return
        if (pickedStreams[next.url] != null) return
        val (type, id) = Stremio.parseKey(next.url) ?: return
        preloadJob = lifecycleScope.launch {
            val s = try {
                stremioRepo.autoPick(type, id, lastStream?.takeIf { it.key() !in deadSources }, exclude = deadSources.toSet())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (s != null && s.playable && pickedStreams[next.url] == null) {
                pickedStreams[next.url] = s
                preloadedAt[next.url] = System.currentTimeMillis()
                preloadedUrls += next.url
            }
        }
    }

    /** Once a second: the skip pill, and the Up next card at the end of an episode. */
    private val nextTick: Runnable = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 1000)
            // The film is only being looked through: nothing on offer goes by where it is.
            if (liveScrub.active) return hideSkipPill()
            skipTick()
            upNextTick()
            postPlayTick()
        }
    }

    override fun onDoubleTap(zone: GestureLayer.Zone) {
        if (zone == GestureLayer.Zone.CENTER || isLive()) {
            togglePlayPause()
            return
        }
        seekStep(zone == GestureLayer.Zone.RIGHT, tapX, tapY)
    }

    /**
     * One seek by the step (Settings > Playback): a double-tap on a side, the centre's buttons, the
     * tabletop deck's, a remote's arrows. Quick ones the same way add up on the ripple (+10s, +20s…);
     * back with subtitles off shows what was said until it's where it was ("Missed that?"). [x], [y]:
     * where the ripple starts, in the player's coordinates.
     */
    private fun seekStep(forward: Boolean, x: Float, y: Float) {
        // Live, or still loading (no length yet): a seek from here restarted the film.
        if (isLive() || !hasTimeline()) return
        val now = android.os.SystemClock.uptimeMillis()
        if (forward != seekStreakForward || now - seekStreakAt > SEEK_STREAK_MS) seekStreakMs = 0
        seekStreakForward = forward
        seekStreakAt = now
        val step = settings.seekStepMs
        seekStreakMs += step
        val from = player.currentPosition
        val target = if (forward) from + step else (from - step).coerceAtLeast(0)
        player.seekTo(if (player.duration > 0) target.coerceAtMost(player.duration) else target)
        if (!forward) startCatchUp(from)
        com.fahadali.lumora.ui.common.Motion.tick(binding.gestureLayer)
        // YouTube-style (the overlay's, Compose): an arc on that side; quick repeat taps add up.
        overlays.ripple(forward, (if (forward) "+" else "-") + "${seekStreakMs / 1000}s", x, y)
    }

    /**
     * The centre row's side buttons: a seek by the step (anything with a timeline), else the channel.
     * [xInWindow] / [yInWindow]: the button's centre (the ripple starts there; negative: not known,
     * its side of the picture).
     */
    private fun centreSide(forward: Boolean, xInWindow: Float, yInWindow: Float) {
        if (isLive()) {
            zap(if (forward) 1 else -1)
            return
        }
        if (xInWindow < 0f || yInWindow < 0f) {
            seekFromSide(forward)
            return
        }
        // The ripple from the button itself.
        val origin = IntArray(2)
        binding.controls.getLocationInWindow(origin)
        seekStep(forward, xInWindow - origin[0], yInWindow - origin[1])
    }

    /** The ripple's spot for a seek from a button elsewhere (deck, remote): its side of the picture. */
    private fun seekFromSide(forward: Boolean) {
        val w = (binding.root.width - binding.root.paddingLeft - binding.root.paddingRight).toFloat()
        val h = (binding.root.height - binding.root.paddingTop - binding.root.paddingBottom).toFloat()
        seekStep(forward, if (forward) w * 0.8f else w * 0.2f, h / 2)
    }

    override fun onBrightnessDrag(delta: Float) {
        val attrs = window.attributes
        val currentValue = if (attrs.screenBrightness >= 0) attrs.screenBrightness else systemBrightness()
        val value = (currentValue + delta).coerceIn(0.01f, 1f)
        // Top of the range = the panel's full manual brightness.
        attrs.screenBrightness = if (value >= 0.995f) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL else value
        window.attributes = attrs
        showLevel(PlayerOverlaysState.LevelKind.BRIGHTNESS, (value * 100).roundToInt())
    }

    override fun onVolumeDrag(delta: Float) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        // Each drag starts from the phone's volume as it is now (the keys may have changed it).
        if (!volumeDragging) {
            volumeDragging = true
            volumeLevel = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
        }
        volumeLevel = (volumeLevel + delta * max).coerceIn(0f, max.toFloat())
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, volumeLevel.roundToInt(), 0)
        val pct = (volumeLevel / max * 100).roundToInt()
        showLevel(if (pct == 0) PlayerOverlaysState.LevelKind.MUTE else PlayerOverlaysState.LevelKind.VOLUME, pct)
    }

    override fun onHorizontalDrag(total: Float) {
        if (isLive()) {
            val dir = if (total > 0) getString(R.string.previous_channel) else getString(R.string.next_channel)
            if (abs(total) > ZAP_THRESHOLD) showIndicator(if (total > 0) PlayerOverlaysState.IndicatorKind.PREVIOUS else PlayerOverlaysState.IndicatorKind.NEXT, dir, null)
            return
        }
        // Nothing known about the length yet (still loading): no seeking.
        if (!hasTimeline()) return
        // Full-width swipe = 2 minutes, scaled down for short content.
        val range = minOf(120_000L, player.duration)
        // From where the drag began: the film itself moves along with it.
        val here = liveScrub.from ?: player.currentPosition
        val target = (here + (total * range).toLong()).coerceIn(0, player.duration)
        seekPreviewMs = target
        if (canScrubLive()) liveScrub.to(target)
        val diff = (target - here) / 1000
        val sign = if (diff >= 0) "+" else "-"
        showIndicator(
            if (diff >= 0) PlayerOverlaysState.IndicatorKind.SEEK_FORWARD else PlayerOverlaysState.IndicatorKind.SEEK_BACK,
            getString(R.string.player_seek_preview, formatTime(target), sign, abs(diff).toInt()), null,
        )
    }

    override fun onHorizontalEnd(total: Float) {
        if (isLive()) {
            // Swipe right = previous channel, like flipping pages.
            if (abs(total) > ZAP_THRESHOLD) zap(if (total > 0) -1 else 1)
        } else {
            if (liveScrub.active) endScrub(seekPreviewMs) else seekPreviewMs?.let(player::seekTo)
        }
        seekPreviewMs = null
    }

    // ── Multi-finger ──

    override fun onPinch(zoomIn: Boolean) {
        // Walk through every picture shape: spread = next, pinch = previous. The owner wants all
        // five on the gesture (a two-state pinch left Fit / Stretch / 16:9 on the button only).
        aspectTouched = true
        resizeModeIndex = (resizeModeIndex + if (zoomIn) 1 else -1).mod(AspectMode.entries.size)
        val target = AspectMode.from(resizeModeIndex)
        applyAspect()
        // Picture breathes into its new shape.
        binding.playerView.scaleX = if (zoomIn) 0.94f else 1.06f
        binding.playerView.scaleY = binding.playerView.scaleX
        binding.playerView.animate().scaleX(1f).scaleY(1f).setDuration(com.fahadali.lumora.ui.main.SectionMotion.FAST_DURATION_MS)
            .setInterpolator(com.fahadali.lumora.ui.main.SectionMotion.FAST_SPATIAL).start()
        showBanner(getString(target.label))
    }

    override fun onTwoFingerTap() {
        togglePlayPause()
        // What was asked for: isPlaying is still false while it buffers back in (it said "Paused").
        showBanner(getString(if (player.playWhenReady) R.string.gesture_play else R.string.gesture_pause))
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
                aspectTouched = true
                resizeModeIndex = (resizeModeIndex + dx).mod(AspectMode.entries.size)
                applyAspect()
                showBanner(getString(AspectMode.from(resizeModeIndex).label))
            }
            dy != 0 -> {
                val on = dy < 0
                sessionSubs = on
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on).build()
                showBanner(getString(if (on) R.string.gesture_subs_on else R.string.gesture_subs_off))
            }
        }
    }

    override fun onGestureEnd() {
        volumeDragging = false
        handler.removeCallbacks(hideIndicator)
        handler.postDelayed(hideIndicator, 600)
    }

    /** A volume drag is under way (it started from the phone's volume, read once per drag). */
    private var volumeDragging = false

    private fun systemBrightness(): Float = try {
        Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
    } catch (_: Settings.SettingNotFoundException) {
        0.5f
    }

    // ── Remote / keyboard ───────────────────────────────────────────────────────

    /** TV remote / keyboard arrows while the controls are hidden: seek (VOD) or change channel (live). */
    private fun remoteSeek(forward: Boolean) = seekFromSide(forward)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // Locked: keys do nothing (the volume keys still do what the phone does with them).
        if (locked && keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && keyCode != KeyEvent.KEYCODE_VOLUME_MUTE) {
            showUnlock()
            return true
        }
        if (stillWatchingFor != null && keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && keyCode != KeyEvent.KEYCODE_VOLUME_MUTE) {
            // Keys go to Continue unless one of its buttons already has them (the overlay's focus).
            if (!overlays.stillWatchingFocused) overlays.focusContinue()
            return super.onKeyDown(keyCode, event)
        }
        // The channel list is up (or its rows have focus in the tabletop deck): the arrows move
        // through it (R3-06, P66), never zap or seek under it; a digit or letter goes into its search.
        if (::drawer.isInitialized && (drawer.isOpen || drawer.hasFocus)) {
            val typed = event.unicodeChar.takeIf { it != 0 && !event.isCtrlPressed && !event.isAltPressed }?.toChar()
            if (typed != null && typed.isLetterOrDigit() && currentFocus !is android.widget.EditText && drawer.type(typed.toString())) return true
            // Backspace with a row focused takes the search's last character back.
            if (keyCode == KeyEvent.KEYCODE_DEL && currentFocus !is android.widget.EditText && drawer.erase()) return true
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_SPACE,
                -> return super.onKeyDown(keyCode, event)
            }
        }
        // Arrows act on the video only while the controls are hidden; with them up, they move focus.
        if (!controlsShown && !sheet.isOpen) when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isLive()) setControlsVisible(true) else remoteSeek(keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (isLive() && channels.size > 1) zap(if (keyCode == KeyEvent.KEYCODE_DPAD_UP) 1 else -1)
                else { setControlsVisible(true); controlsUi.focusPlay() }
                return true
            }
        }
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (!isLive()) remoteSeek(true)
            KeyEvent.KEYCODE_MEDIA_REWIND -> if (!isLive()) remoteSeek(false)
            KeyEvent.KEYCODE_MEDIA_PLAY -> player.play()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> player.pause()
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> zap(1)
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> zap(-1)
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> togglePlayPause()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                if (!controlsShown) { setControlsVisible(true); controlsUi.focusPlay() }
                else return super.onKeyDown(keyCode, event)
            else -> return super.onKeyDown(keyCode, event)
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

    private fun pipParams(): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val size = player.videoSize
        val ratio = if (size.width > 0 && size.height > 0) {
            val r = size.width * size.pixelWidthHeightRatio / size.height
            Rational((r.coerceIn(0.42f, 2.38f) * 1000).toInt(), 1000)
        } else {
            Rational(16, 9)
        }
        return PictureInPictureParams.Builder().setAspectRatio(ratio).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(wantsPip())
        }.build()
    }

    /**
     * Whether leaving the player should shrink it into a window. The user's intent to watch, not
     * `isPlaying`: a stream that is still buffering should follow them, while "Finding a source…"
     * (IDLE, nothing to show yet) should not.
     */
    private fun wantsPip(): Boolean = player.playWhenReady &&
        (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY)

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) pipParams()?.let(::setPictureInPictureParams)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ auto-enters via setAutoEnterEnabled; older versions need a manual call.
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S && wantsPip()) {
            pipParams()?.let(::enterPictureInPictureMode)
        }
    }

    override fun onPictureInPictureModeChanged(isInPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        // The opening screen (title, Back, wash) is for the full screen only.
        controlsUi.opening = !isInPip && overlays.buffering && !firstFrameShown && !errorShown && coverFor == null
        if (isInPip) {
            // The lock is for the full screen (a PiP window has no touches to stop).
            unlock(quiet = true)
            setControlsVisible(false)
            overlays.indicator = null
            overlays.levelShown = false
            notice.hide()
            // No room for a panel or an error block in a window that size.
            if (sheet.isOpen) sheet.close()
            if (drawer.isOpen) drawer.close()
            setErrorShown(false)
            // Too small for it: the plain spinner carries on if it's still loading.
            hideLoadingCover(fade = false)
            // Nor the Up next card (its countdown waits until it's full screen again).
            upNextCard?.hide(animate = false)
            upNextCountdown?.pause()
            postPlayCard?.hide(animate = false)
        } else if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            // The user dismissed the PiP window.
            finish()
        }
        // No deck in a window that size; back once it's full screen again.
        applyTabletop()
    }

    override fun onPause() {
        super.onPause()
        // Save here too: the screen we return to starts before our onStop runs.
        if (!isInPip()) saveProgress()
    }

    override fun onStart() {
        super.onStart()
        lineUp.start()
        secondSubs?.run(true)
        app.torrentsIfStarted?.resumeStream()
        scanForTvs(active = false)
        updateCastButton()
        handler.removeCallbacks(nextTick)
        handler.post(nextTick)
        handler.removeCallbacks(placeTick)
        handler.postDelayed(placeTick, PlayerRules.KEEP_PLACE_MS)
        if (coverMedia) {
            handler.removeCallbacks(coverTick)
            handler.post(coverTick)
        }
        // Back with "Still watching?" still up: a fresh minute to answer.
        if (stillWatchingFor != null) restartStillWatchingTimer()
    }

    override fun onStop() {
        lineUp.stop()
        secondSubs?.run(false)
        handler.removeCallbacks(nextTick)
        handler.removeCallbacks(placeTick)
        handler.removeCallbacks(coverTick)
        // Nothing that runs out in the background may start the next episode: the Up next countdown
        // stops (it counts from the start next time), and "Still watching?" stays up, paused, with no timer.
        cancelUpNextCountdown()
        stopStillWatchingTimer()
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
            controlsUi.behindLive = null
            // A recap's timer mustn't start it in the background; "Missed that?" stops too, and
            // "What was that?" gives the subtitles back.
            endRecap(play = false)
            stopCatchUp()
            endWhatWasThat()
            // Paused anyway (screen off, another app): the sleep timer has nothing left to stop.
            if (bedtime.armed) disarmBedtime(banner = false)
            // Still in the background: the torrent kept pulling data for a film nobody was watching.
            app.torrentsIfStarted?.pauseStream()
        }
    }

    // -- Tracks / speed / sleep ----------------------------------------------------

    private data class TrackOption(val label: String, val group: Tracks.Group?, val index: Int)

    private fun trackOptions(type: Int): List<TrackOption> =
        player.currentTracks.groups.filter { it.type == type }.flatMap { g ->
            (0 until g.length).filter { g.isTrackSupported(it) }.map { g to it }
        }.mapIndexed { n, (g, i) ->
            val f = g.getTrackFormat(i)
            val lang = f.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }?.let { java.util.Locale.forLanguageTag(it).displayLanguage }?.takeIf { it.isNotBlank() }
            val channels = when {
                f.channelCount > 2 -> "${f.channelCount - 1}.1"
                f.channelCount == 2 -> getString(R.string.audio_stereo)
                f.channelCount == 1 -> getString(R.string.audio_mono)
                else -> null
            }
            val extra = listOfNotNull(channels, f.codecs?.substringBefore('.')?.uppercase()).joinToString(" / ")
            val name = PlayerRules.trackName(f.label, lang, n) { getString(R.string.track_n, it) }
            TrackOption(if (extra.isEmpty()) name else "$name  ($extra)", g, i)
        }

    // ── Sound and picture: docks that stay open, like the subtitles' ──

    private val soundDock = DockLists()
    private val pictureDock = DockLists()
    /** What the dock that is up says, asked again after every change; null: none is up (the subtitles' has its own). */
    private var dockFill: (() -> Unit)? = null

    private fun openDock(title: String, dock: DockLists, fill: () -> Unit) = openDock(title, null, fill) { ListsDock(dock) }

    private fun openDock(title: String, heightDp: Float?, fill: () -> Unit, content: @androidx.compose.runtime.Composable () -> Unit) {
        // The subtitles stand over it, whatever it is about.
        sheet.onDock = { px ->
            if (px == 0) dockFill = null
            val h = binding.playerView.height
            subtitles.dock(if (px > 0 && h > 0) px.toFloat() / h else 0f)
        }
        fill()
        sheet.dock(title, heightDp, content)
        dockFill = fill
    }

    /** The Audio pill: the film's tracks, how it sounds, and on live TV another channel's sound, side by side. */
    private fun showAudioTracks() = openDock(getString(R.string.sound), soundDock, ::fillSound)

    private fun fillSound() {
        fun again(change: () -> Unit): () -> Unit = {
            change()
            fillSound()
        }
        val disabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO)
        val tracks = trackOptions(C.TRACK_TYPE_AUDIO).mapIndexedNotNull { n, o ->
            val g = o.group ?: return@mapIndexedNotNull null
            DockRow("a:$n", o.label.toString(), checked = !disabled && g.isTrackSelected(o.index), onPick = again { selectAudioTrack(g, o.index) })
        }
        val modes = EvenSound.Mode.entries.map { m ->
            val (label, detail) = when (m) {
                EvenSound.Mode.OFF -> R.string.sound_off to R.string.sound_off_detail
                EvenSound.Mode.AUTO -> R.string.sound_auto to if (evenSound.headphones) R.string.sound_auto_headphones else R.string.sound_auto_speaker
                EvenSound.Mode.DIALOGUE -> R.string.sound_dialogue to R.string.sound_dialogue_detail
                EvenSound.Mode.NIGHT -> R.string.sound_night to R.string.sound_night_detail
            }
            DockRow("m:$m", getString(label), getString(detail), checked = evenSound.mode == m, onPick = again { evenSound.mode = m }, lines = 2)
        }
        val levelling = evenSound.levelChannels
        val level = DockRow(
            "level", getString(R.string.sound_level), getString(if (levelling) R.string.sound_level_on else R.string.sound_level_off),
            checked = levelling, onPick = again { evenSound.levelChannels = !levelling }, lines = 2,
        )
        // Moved by ear, against the lips on screen: applied at every step, the film plays on.
        val delay = DockRow(
            "delay", getString(R.string.sound_delay_row, SoundDelay.label(evenSound.delayMs)),
            getString(if (evenSound.bluetooth) R.string.sound_delay_bluetooth else R.string.sound_delay_detail), lines = 2,
            steps = DockSteps(again { evenSound.delayMs = SoundDelay.next(evenSound.delayMs, -1) }, again { evenSound.delayMs = SoundDelay.next(evenSound.delayMs, 1) }),
        )
        val other: List<DockRow>? = if (!isLive()) null else buildList<DockRow> {
            val ch = otherSound.channel
            if (ch == null) add(DockRow("pick", getString(R.string.other_sound_pick), getString(R.string.other_sound_detail), lines = 2, onPick = { sheet.close(); pickOtherSound() }))
            else {
                add(DockRow("own", getString(R.string.other_sound_off), onPick = again { otherSound.stop() }))
                add(DockRow("of", com.fahadali.lumora.ui.common.Titles.clean(ch.name), checked = true) { sheet.close(); pickOtherSound() })
                add(DockRow("time", getString(R.string.r2p_subs_sync_row, otherSound.offsetLabel()), steps = DockSteps(again { otherSound.moveBy(-200) }, again { otherSound.moveBy(200) })))
                add(DockRow("hint", getString(R.string.other_sound_hint), lines = 3))
            }
        }
        soundDock.lists = listOfNotNull<Pair<String, List<DockRow>>>(
            // The delay under the tracks: in sight, where the other list would hide it below five rows.
            (getString(R.string.audio_track) to tracks + delay).takeIf { tracks.isNotEmpty() },
            getString(R.string.sound) to modes + level,
            other?.let { getString(R.string.other_sound) to it },
        )
    }

    /** One of the film's audio tracks; the next episode keeps it: its language and role (commentary, SDH…). */
    private fun selectAudioTrack(g: Tracks.Group, i: Int) {
        val f = g.getTrackFormat(i)
        sessionAudio = f.language
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
            .setPreferredAudioLanguage(f.language)
            .setPreferredAudioRoleFlags(f.roleFlags)
            .build()
    }

    /** The picture's shape and its brightness boost, side by side: go through them and see each on the film. */
    private fun showPicture() = openDock(getString(R.string.cine_player_picture_shape), pictureDock, ::fillPicture)

    private fun fillPicture() {
        pictureDock.lists = listOf(
            getString(R.string.cine_player_picture_shape) to AspectMode.entries.mapIndexed { i, m ->
                DockRow("s:$i", getString(m.label), checked = i == resizeModeIndex) {
                    aspectTouched = true
                    resizeModeIndex = i
                    applyAspect()
                    fillPicture()
                }
            },
            getString(R.string.boost) to BOOST_STEPS.mapIndexed { i, (name, _) ->
                DockRow("b:$i", if (i == 0) getString(R.string.off) else name, checked = i == boostLevel) {
                    boostLevel = i
                    settings.prefs.edit().putInt(KEY_BOOST, i).apply()
                    applyBoost()
                    actionsKey = null
                    updateActions()
                    fillPicture()
                }
            },
        )
    }

    // ── The sound of another channel (OtherSound) ──

    private val otherSound by lazy {
        OtherSound(this, sources, player) { ch -> showBanner(getString(R.string.other_sound_lost, com.fahadali.lumora.ui.common.Titles.clean(ch.name))) }
    }

    /** The channel whose picture has another one's sound. */
    private var otherSoundFor: String? = null

    /** The channel list is open to pick a sound, not a picture. */
    private var pickingSound = false

    private fun pickOtherSound() {
        pickingSound = true
        drawer.open(channels, index, zapKey, getString(R.string.other_sound_pick))
    }

    private fun soundPicked(pick: ChannelDrawer.Pick) {
        pickingSound = false
        val ch = pick.list.getOrNull(pick.index) ?: return
        val playing = current ?: return
        if (ch.url == playing.url) {
            otherSound.stop()
            return
        }
        otherSoundFor = playing.url
        otherSound.start(ch, playlistUserAgent)
        // Back to the dock: its timing is the next thing wanted.
        showAudioTracks()
    }

    private val pickSubtitle = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) subtitles.attach(uri, null)
    }

    /**
     * Every player menu (no white dialogs over the video): M3E panels in the panel slot, in the
     * title's colours (their theme follows this activity's LumenHost by itself).
     */
    private val sheet: PlayerSheet by lazy {
        PlayerSheet(
            binding.panelSlot,
            // The Up next card steps out of its way at once (its countdown waits). "Start over" was
            // for the title's first moments: a panel is something else now (P62).
            onOpened = { setControlsVisible(false); hideUpNext(); hidePostPlay(); endResumeOffer() },
            // Back to all the buttons after a choice (no extra tap to reach the next setting);
            // they fade away on their own timer if nothing else is needed.
            onClosed = {
                handler.postDelayed({ if (!sheet.isOpen && !isFinishing) setControlsVisible(true) }, 230)
                // With keys: back to the action that opened it (the overlay's slots are new ones). A
                // panel that took its place (a pick in More) keeps it for when that one closes.
                val opener = actionOpener
                if (opener != null && !binding.root.isInTouchMode) {
                    handler.postDelayed({
                        if (!sheet.isOpen && controlsShown && actionOpener == opener) {
                            actionOpener = null
                            controlsUi.focusSlot(opener)
                        }
                    }, FOCUS_BACK_MS)
                }
                // The doze question closed (picked or not): it plays.
                if (dozeHoldFor != null) handler.post { releaseDoze() }
            },
        ).also { it.pictureTop = ::pictureTopInSlot }
    }

    /**
     * The picture's top edge in the panel slot (px) while it is letterboxed (its frame starts below
     * the slot's top); null when it fills the height (Fill / Zoom, nothing playing yet). The bottom
     * sheet covers the picture rather than stopping just short of it.
     */
    private fun pictureTopInSlot(): Int? {
        val frame = binding.playerView.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_content_frame) ?: return null
        val slot = binding.panelSlot
        if (frame.height <= 0 || slot.height <= 0 || !frame.isShown) return null
        val f = IntArray(2).also(frame::getLocationInWindow)
        val s = IntArray(2).also(slot::getLocationInWindow)
        val top = f[1] - s[1]
        return top.takeIf { it > 0 && frame.height < slot.height }
    }

    /**
     * Quality: Auto (adaptive) or a fixed rendition. Lists every video rendition the stream
     * offers (HLS/DASH ladders), best first, as "1080p · 5.2 Mbps".
     */
    /**
     * The usual name for a video size. Films are often cropped to scope (1920×804), so go by width
     * first: 1920 wide is "1080p" whatever the height.
     */
    private fun qualityHeight(w: Int, h: Int): Int = PlayerRules.qualityHeight(w, h)

    private fun qualityName(w: Int, h: Int): String? = PlayerRules.qualityName(w, h)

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
        sheet.list(getString(R.string.quality), labels, checked) { i ->
            val b = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            if (i > 0) {
                val o = options[i - 1]
                b.setOverrideForType(TrackSelectionOverride(o.group!!.mediaTrackGroup, o.index))
            }
            player.trackSelectionParameters = b.build()
            showBanner(labels[i].substringBefore("  ·"))
        }
    }

    private val subtitles: SubtitleController by lazy {
        SubtitleController(
            this, player, binding.playerView.subtitleView, pickSubtitle, sheet,
            // What the source was built from: a downloaded IPTV title rebuilds from its FILE, never
            // its item's online url (W6-POLISH; QueuePlay.rebuildSource).
            rebuild = { subs ->
                current?.let { ch -> QueuePlay.rebuildSource(queueMode, ch, resolved, pickedStreams[ch.url]) }
                    ?.let { sources.create(it, playlistUserAgent, false, subs, ownLook) }
            },
            notify = { text, long -> showBanner(text, long) },
        )
    }

    // ── Subtitles: one dock that stays open ([SubtitleDock]) ──

    private val subtitleDock: SubtitleDockState = SubtitleDockState(
        onStyle = {
            subtitles.restyle(it)
            subtitleDock.style = it
            dockStyled = true
            dockSample()
        },
        onNudge = {
            subtitles.beginSync(selectedText()?.id)
            subtitles.nudge(it)
            subtitleDock.sync = subtitles.offsetLabel()
        },
        onResetSync = {
            subtitles.nudge(-subtitles.offsetMs)
            subtitleDock.sync = subtitles.offsetLabel()
        },
        onOwnLook = {
            ownLook.wanted = it
            settings.prefs.edit().putBoolean(KEY_OWN_LOOK, it).apply()
            wearLook()
        },
    )
    /** The dock is up. */
    private var dockUp = false
    /** The look was changed since it opened: with the subtitles off a line of ours shows it too. */
    private var dockStyled = false
    /** The online file just picked: ticked at once, its track comes a moment later. */
    private var dockPick: String? = null

    /** The dock came ([px] of the film's foot) or went (0). */
    private fun onDock(px: Int) {
        dockUp = px > 0
        if (!dockUp) { dockStyled = false; dockPick = null }
        val h = binding.playerView.height
        subtitles.dock(if (dockUp && h > 0) px.toFloat() / h else 0f)
        dockSample()
    }

    /** While the film says nothing a line of ours stands where its subtitles do: every change is seen at once. */
    private fun dockSample() {
        val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val silent = player.currentCues.cues.isEmpty()
        val line = if (dockUp && silent && (!off || dockStyled)) getString(R.string.subs_preview_line) else null
        subtitles.sample(line)
        if (line != null) secondSubs?.over(line, true) else secondSubs?.over(player.currentCues)
    }

    /**
     * The Subtitles pill: everything at once, and nothing in it closes it. The film's own tracks and the addons' files (yours by
     * file, every other language by its best), the second language, timing and look. What comes in later joins in place.
     */
    private fun showSubtitleTracks() {
        val ch = current ?: return
        if (stremioCover(ch)) {
            startAddonSubs(ch)
            val at = resolved?.takeIf { sourceSetFor == ch.url }
            val (type, id) = Stremio.parseKey(ch.url) ?: ("" to "")
            fileSubs.onMade = { if (dockUp && current === ch) fillDock() }
            if (at != null && id.isNotEmpty()) fileSubs.playing(at, pickedStreams[ch.url] ?: lastStream, type, id, ask = true)
        }
        sheet.onDock = ::onDock
        fillDock()
        sheet.dock(getString(R.string.subtitles)) { SubtitleDock(subtitleDock) }
        val waiting = addonSubs?.takeIf { stremioCover(ch) && addonSubsFor == ch.url && readyAddonSubs(ch.url) == null } ?: return
        lifecycleScope.launch {
            try {
                waiting.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // An empty answer: the list says there's nothing online.
            }
            if (dockUp && current === ch) fillDock()
        }
    }

    private fun fillDock() {
        val ch = current ?: return
        val online = stremioCover(ch)
        val files = if (online) readyAddonSubs(ch.url) else emptyList()
        val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val showing = if (off) null else subtitles.sourceOf(selectedText()?.id)
        if (showing != null && showing == dockPick) dockPick = null
        val ticked = dockPick ?: showing
        val want = textLanguage() ?: Locale.getDefault().language
        fun same(lang: String?) = com.fahadali.lumora.data.Lang.same(lang, want)
        fun named(lang: String?) = languageName(lang).ifEmpty { lang?.uppercase().orEmpty() }
        val rows = ArrayList<DockRow>()
        rows += DockRow("off", getString(R.string.off), checked = off && dockPick == null) { dockPick = null; subtitlesOff(); fillDock() }
        player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEachIndexed { gi, g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                // One of the addons' files that is in already has its row among them.
                val from = subtitles.sourceOf(f.id)
                if (from != null && files.orEmpty().any { it.url == from }) continue
                val lang = languageName(f.language).ifEmpty { null }
                // The first row is "Off".
                val name = PlayerRules.trackName(f.label, lang, rows.size - 1) { getString(R.string.track_n, it) }
                val label = when {
                    SubtitleController.AUTO in f.id.orEmpty() -> getString(R.string.r2p_subs_online_row, lang ?: name)
                    SubtitleController.SIDELOADED in f.id.orEmpty() -> getString(R.string.r2p_subs_added_row, lang ?: name)
                    else -> lang ?: name
                }
                rows += DockRow("t:$gi:$i:${f.id}", label, f.label?.takeIf { lang != null && it != lang && it !in label }, checked = !off && dockPick == null && g.isTrackSelected(i)) {
                    dockPick = null
                    selectSubtitleTrack(g, i)
                    fillDock()
                }
            }
        }
        fun file(s: com.fahadali.lumora.data.stremio.SubtitleItem) = DockRow(
            "o:${s.url}", named(s.lang), (subtitleLine(s).trim().replace("\n", " · ").ifEmpty { null } ?: s.source), checked = s.url == ticked,
        ) {
            dockPick = s.url
            attachOnlineSubtitles(s)
            fillDock()
        }
        when {
            files == null -> rows += DockRow("asking", getString(R.string.r2p_subs_looking))
            else -> {
                files.filter { same(it.lang) }.take(ONLINE_SUB_ROWS).forEach { rows += file(it) }
                val others = files.filterNot { same(it.lang) }.groupBy { named(it.lang) }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
                // Each other language by the file that is on, else its best.
                others.values.forEach { l -> rows += file(l.firstOrNull { it.url == ticked } ?: l.first()) }
            }
        }
        if (rows.size == 1) rows += DockRow("none", getString(R.string.r2p_subs_none_in_video))
        rows += DockRow("file", getString(R.string.subs_load_file)) { subtitles.loadFromDevice() }
        if (ch.kind != Kind.LIVE && !isStremio) rows += DockRow("search", getString(R.string.subs_search_online)) {
            val item = queueItems.getOrNull(index)
            subtitles.searchOnline(SubtitleController.whatFor(item?.title ?: ch.name, item?.subtitle ?: ch.groupTitle))
        }
        subtitleDock.subtitles = rows.distinctBy { it.id }

        val now = settings.secondSubtitles
        fun second(code: String?) {
            settings.secondSubtitles = code
            loadSecond(ch, said = true)
            fillDock()
        }
        subtitleDock.second = if (files.isNullOrEmpty()) emptyList() else buildList {
            add(DockRow("off", getString(R.string.off), checked = now == null) { second(null) })
            files.map { it.lang }.distinctBy { named(it) }.sortedBy { named(it).lowercase() }.forEach { code ->
                add(DockRow("l:${named(code)}", named(code), checked = now != null && com.fahadali.lumora.data.Lang.same(code, now)) { second(code) })
            }
        }
        subtitleDock.style = subtitles.style
        val id = selectedText()?.id
        subtitleDock.sync = if (!off && subtitles.syncable(id)) subtitles.offsetLabelFor(id) else null
    }

    /** One of the video's subtitle tracks, kept for the next episode (its language and role). */
    private fun selectSubtitleTrack(g: Tracks.Group, i: Int) {
        val f = g.getTrackFormat(i)
        sessionSubs = true
        sessionText = f.language
        // The default for the next films and shows too (it lived for this session only).
        settings.rememberSubtitles(true, f.language)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
            .setPreferredTextLanguage(f.language)
            .setPreferredTextRoleFlags(f.roleFlags)
            .build()
    }

    private fun subtitlesOff() {
        sessionSubs = false
        settings.rememberSubtitles(false, null)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

    /**
     * The subtitles button held: off, or on again with the track that was on (else your language's, else
     * the first; none in the video: the addons' best, as at the start). Kept for the next title, like Off.
     */
    private fun toggleSubtitles() {
        endWhatWasThat()
        fun say(what: String) = showBanner(getString(R.string.cine_player_label_state, getString(R.string.subtitles), what))
        val params = player.trackSelectionParameters
        if (C.TRACK_TYPE_TEXT !in params.disabledTrackTypes && selectedText() != null) {
            subtitlesOff()
            say(getString(R.string.off))
            return
        }
        if (textTracksAvailable()) {
            forceSubtitlesOn()
            val lang = player.trackSelectionParameters.overrides.values.firstOrNull { o ->
                o.type == C.TRACK_TYPE_TEXT && player.currentTracks.groups.any { it.mediaTrackGroup == o.mediaTrackGroup }
            }?.let { it.mediaTrackGroup.getFormat(it.trackIndices.first()).language }
            sessionSubs = true
            if (lang != null) sessionText = lang
            settings.rememberSubtitles(true, lang)
            say(languageName(lang).ifEmpty { getString(R.string.subs_on_short) })
            return
        }
        if (current?.url?.let(Stremio::parseKey) == null) {
            showBanner(getString(R.string.lumora_no_subtitles))
            return
        }
        sessionSubs = true
        settings.rememberSubtitles(true, null)
        player.trackSelectionParameters = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        autoSubsFor = null
        maybeAutoSubtitles()
    }

    /** An addon's subtitle file, in next to the stream at this point (its language is kept for next time). */
    private fun attachOnlineSubtitles(s: com.fahadali.lumora.data.stremio.SubtitleItem) {
        sessionSubs = true
        sessionText = s.lang
        settings.rememberSubtitles(true, s.lang)
        subtitles.attach(android.net.Uri.parse(s.url), s.lang)
    }

    // ── Brightness boost (dark / badly tone-mapped files) ──

    /** Index into [BOOST_STEPS]; remembered across videos. */
    private var boostLevel = 0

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

    /** Speed on an M3E slider: it applies as it moves; the panel stays until it's put away. */
    private fun showSpeed() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val checked = speeds.indexOfFirst { it == player.playbackParameters.speed }.let { if (it < 0) 2 else it }
        sheet.slider(
            getString(R.string.playback_speed), speeds.map { "${it}x" }, checked,
            reset = 2, resetText = getString(R.string.r3pnl_speed_normal),
        ) { i -> player.setPlaybackSpeed(speeds[i]) }
    }

    // ── Bedtime mode (W11-A) ──

    private val bedtime = BedtimeController()
    /** The last touch (doze detection), and what was playing then and where. */
    private var lastTouchAt = System.currentTimeMillis()
    private var touchUrl: String? = null
    private var touchPosMs = 0L
    /** Episodes that ended since the last touch: unwatched again if it was a doze. */
    private val endedUntouched = ArrayList<String>()
    /** A doze is being put away: saves keep the plain position, never "finished" ([saveProgress]). */
    private var dozing = false
    /** Due on the clock: since when it has waited for a quiet moment. */
    private var quietWaitFrom = 0L
    private var bedtimeFade: android.animation.ValueAnimator? = null
    /** The window's brightness setting before the fade. */
    private var fadeBrightness: Float? = null
    /** The doze question holds this item's start. */
    private var dozeHoldFor: String? = null
    /** The nightly limit holds this item's start. */
    private var nightHoldFor: String? = null
    private val bedtimePrefs by lazy { getSharedPreferences("bedtime", Context.MODE_PRIVATE) }

    private fun holdsStart(url: String) = recapFor == url || dozeHoldFor == url || nightHoldFor == url

    /** Minutes, a set time, the end of this episode or after two; or off. */
    private fun showSleepTimer() {
        val items = ArrayList<Pair<CharSequence, () -> Unit>>()
        var checked = 0
        val mode = bedtime.mode
        items += getString(R.string.off) to { disarmBedtime(banner = true) }
        if (queueMode) {
            if (mode == BedtimeController.Mode.EndOfEpisode) checked = items.size
            items += getString(R.string.bedtime_end_of_episode) to { armBedtime(BedtimeController.Mode.EndOfEpisode) }
            if (index < channels.lastIndex) {
                if (mode is BedtimeController.Mode.Episodes) checked = items.size
                items += getString(R.string.bedtime_after_two) to { armBedtime(BedtimeController.Mode.Episodes(2)) }
            }
        }
        for (m in intArrayOf(15, 30, 45, 60, 90, 120)) {
            if (mode == BedtimeController.Mode.Minutes(m)) checked = items.size
            items += getString(R.string.minutes_n, m) to { armBedtime(BedtimeController.Mode.Minutes(m)) }
        }
        if (mode is BedtimeController.Mode.At) checked = items.size
        items += (if (mode is BedtimeController.Mode.At) getString(R.string.bedtime_at_short, clock(bedtime.deadline ?: 0)) else getString(R.string.bedtime_at_time)) to { pickBedtime() }
        sheet.list(getString(R.string.sleep_timer), items.map { it.first }, checked) { i -> items[i].second() }
    }

    /**
     * "At a time…": the kit's M3E time picker (dial or typed, 12 / 24 hours as the phone says). It is
     * fold-safe: built from its arguments, it answers on [SleepAtPicker.REQUEST] (onCreate's listener arms
     * Bedtime), so a fold mid-pick keeps the picker and its time.
     */
    private fun pickBedtime() {
        val start = java.util.Calendar.getInstance().apply {
            timeInMillis = bedtime.deadline ?: (System.currentTimeMillis() + 60 * 60_000L)
        }
        // Titled for what it picks (the clock time playback stops), not "Sleep timer": the sheet's
        // durations are the timer; this is its one clock-time choice (round 4 critics).
        val fm = supportFragmentManager
        if (fm.isStateSaved) return
        com.fahadali.lumora.ui.m3e.components.TimePickerDialogFragment.show(
            fm,
            com.fahadali.lumora.ui.m3e.components.TimePickerDialogFragment.newInstance(
                SleepAtPicker.REQUEST,
                start.get(java.util.Calendar.HOUR_OF_DAY),
                start.get(java.util.Calendar.MINUTE) / 5 * 5,
                titleRes = R.string.sleep_timer_stop_at,
            ),
            SleepAtPicker.TAG,
        )
    }

    private fun clock(ms: Long): String = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(ms))

    /** The sleep pill: what's left or when; null when it's off. */
    private fun bedtimeLabel(): String? = when (val m = bedtime.mode) {
        null -> null
        is BedtimeController.Mode.Minutes -> bedtime.deadline?.let { getString(R.string.sleep_timer_on, ((it - System.currentTimeMillis()) / 60_000).coerceAtLeast(1).toInt()) }
        is BedtimeController.Mode.At -> bedtime.deadline?.let { getString(R.string.bedtime_at_short, clock(it)) }
        BedtimeController.Mode.EndOfEpisode -> getString(R.string.bedtime_end_short)
        is BedtimeController.Mode.Episodes -> resources.getQuantityString(R.plurals.bedtime_episodes_short, bedtime.episodesLeft, bedtime.episodesLeft)
    }

    private fun armBedtime(mode: BedtimeController.Mode) {
        cancelBedtimeFade()
        bedtime.arm(mode, System.currentTimeMillis())
        quietWaitFrom = 0L
        noteTouch()
        // Night sound while it's armed (Even sound): loud scenes calmer.
        evenSound.bedtime = true
        handler.removeCallbacks(bedtimeTick)
        if (bedtime.deadline != null) handler.post(bedtimeTick)
        showBanner(when (mode) {
            is BedtimeController.Mode.Minutes -> getString(R.string.bedtime_armed_minutes, mode.minutes)
            is BedtimeController.Mode.At -> getString(R.string.bedtime_armed_at, clock(bedtime.deadline ?: 0))
            BedtimeController.Mode.EndOfEpisode -> getString(R.string.bedtime_armed_end)
            is BedtimeController.Mode.Episodes -> resources.getQuantityString(R.plurals.bedtime_armed_episodes, mode.count, mode.count)
        })
        actionsKey = null
        updateActions()
    }

    private fun disarmBedtime(banner: Boolean) {
        val was = bedtime.armed
        bedtime.disarm()
        handler.removeCallbacks(bedtimeTick)
        cancelBedtimeFade()
        evenSound.bedtime = false
        if (banner && was) showBanner(getString(R.string.bedtime_off))
        actionsKey = null
        updateActions()
    }

    /** On the clock: once due, a quiet moment (nothing said for 3 s), at most a minute's wait, then the fade. */
    private val bedtimeTick = object : Runnable {
        override fun run() {
            if (!bedtime.armed || bedtimeFade != null) return
            val now = System.currentTimeMillis()
            if (bedtime.due(now)) {
                if (quietWaitFrom == 0L) quietWaitFrom = now
                val quiet = transcript.quietAt(player.currentPosition, 1_500L)
                // Nothing to go by (no transcript): no point waiting.
                if (quiet != false || now - quietWaitFrom >= BedtimeController.GRACE_MS || !player.isPlaying) {
                    startBedtimeFade()
                    return
                }
            }
            handler.postDelayed(this, 1000)
        }
    }

    /** Sound and screen down over 30 s; a touch stops it (and the timer: they're awake). */
    private fun startBedtimeFade() {
        if (bedtimeFade != null) return
        val attrs = window.attributes
        fadeBrightness = attrs.screenBrightness
        val from = if (attrs.screenBrightness >= 0) attrs.screenBrightness else systemBrightness()
        setControlsVisible(false)
        if (sheet.isOpen) sheet.close()
        bedtimeFade = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = BedtimeController.FADE_MS
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                otherSound.setLevel(1f - t)
                window.attributes = window.attributes.apply { screenBrightness = (from * (1f - t)).coerceAtLeast(0.01f) }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (bedtimeFade !== animation) return
                    bedtimeFade = null
                    goodnight()
                }
            })
            start()
        }
    }

    private fun cancelBedtimeFade() {
        val fade = bedtimeFade ?: return
        bedtimeFade = null
        fade.cancel()
        otherSound.setLevel(1f)
        window.attributes = window.attributes.apply {
            screenBrightness = fadeBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    /** Bedtime's end: paused where it was, kept, and the player closed (remembered when it was a doze). */
    private fun goodnight() {
        player.playWhenReady = false
        // Decided once, before the save (R1-03): the save and rememberDoze agree on whether it was a
        // doze, even when the 25 minutes run out between the two.
        val doze = dozeApplies()
        dozing = doze
        // Not over a finished episode's "done" (saved as it ended).
        if (player.playbackState != Player.STATE_ENDED) saveProgress()
        rememberDoze(doze)
        bedtime.disarm()
        evenSound.bedtime = false
        finish()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        noteTouch()
        // Someone's there at the end: the post-play card stays longer.
        if (postPlayHolding) {
            handler.removeCallbacks(postPlayDone)
            handler.postDelayed(postPlayDone, POST_PLAY_HOLD_MS)
        }
        // Awake after all: the fade stops, and the timer with it.
        if (bedtimeFade != null) {
            cancelBedtimeFade()
            disarmBedtime(banner = false)
            showBanner(getString(R.string.bedtime_awake))
        }
    }

    private fun noteTouch() {
        lastTouchAt = System.currentTimeMillis()
        touchUrl = current?.url
        touchPosMs = if (::player.isInitialized) player.currentPosition else 0L
        endedUntouched.clear()
        // Awake after all (the "comes out" banner after the end of the queue): saves are normal again.
        if (!isFinishing) dozing = false
    }

    /**
     * Played on 25 minutes or more without a touch and then stopped by itself (bedtime, the end
     * of the queue): a doze. Remembered for this item (the next start asks where to go on from),
     * and the episodes that played to their end meanwhile are unwatched again.
     */
    private fun rememberDoze(dozed: Boolean = dozeApplies()) {
        val stopped = current ?: return
        val dozedUrl = touchUrl ?: return
        val now = System.currentTimeMillis()
        if (stopped.kind == Kind.LIVE || !dozed) return
        // The saves after this one (onPause / onStop) keep the position as left untouched (no tick).
        dozing = true
        if (endedUntouched.isNotEmpty()) {
            // After every save still running (R1-03): one started just before (an episode's end, the
            // credits, the zap to the next one) ticks as it lands, and it landed after the un-tick.
            val untick = endedUntouched.toList()
            val store = app.watchedFor(owner(stopped))
            val running = inFlightSaves.filter { it.isActive }
            if (running.isEmpty()) store.setAll(untick, false)
            else app.appScope.launch {
                running.joinAll()
                store.setAll(untick, false)
            }
        }
        bedtimePrefs.edit().putString(dozeKey(stopped.url), listOf(dozedUrl, touchPosMs, player.currentPosition, now).joinToString("\n")).apply()
    }

    /** What [rememberDoze] will find: stopped after 25 minutes or more without a touch. */
    private fun dozeApplies(): Boolean {
        val stopped = current ?: return false
        if (touchUrl == null || stopped.kind == Kind.LIVE) return false
        return BedtimeController.dozed(lastTouchAt, System.currentTimeMillis())
    }

    private class Doze(val url: String, val atMs: Long, val stoppedMs: Long)

    private fun dozeKey(url: String) = "dozed_${url.hashCode().toUInt()}_${url.length}"

    /** This item's doze (once: it's taken), if it's from the last few days. */
    private fun takeDoze(url: String): Doze? {
        val raw = bedtimePrefs.getString(dozeKey(url), null) ?: return null
        bedtimePrefs.edit().remove(dozeKey(url)).apply()
        val f = raw.split('\n')
        val whenMs = f.getOrNull(3)?.toLongOrNull() ?: return null
        if (System.currentTimeMillis() - whenMs > DOZE_KEEP_MS) return null
        return Doze(f[0], f.getOrNull(1)?.toLongOrNull() ?: return null, f.getOrNull(2)?.toLongOrNull() ?: 0L)
    }

    /** "You dozed off": from where you dozed, or where it stopped. Never moved there by itself. */
    private fun offerDoze(ch: ChannelEntity, d: Doze, resumeAt: Long?) {
        val same = d.url == ch.url
        val other = if (same) -1 else channels.indexOfFirst { it.url == d.url }
        if (!same && other < 0) return
        dozeHoldFor = ch.url
        val dozed = if (same) getString(R.string.bedtime_from_dozed, formatTime(d.atMs))
        else getString(R.string.bedtime_from_dozed_in, channels[other].name, formatTime(d.atMs))
        val stopped = getString(R.string.bedtime_where_stopped, formatTime(resumeAt ?: d.stoppedMs))
        sheet.list(getString(R.string.bedtime_dozed_title), listOf(dozed, stopped), 0) { i ->
            if (i != 0) return@list
            if (same) {
                if (sourceSetFor == ch.url) player.seekTo(d.atMs) else replayFrom = d.atMs
            } else {
                // The episode it was really on: there, at that point.
                dozeHoldFor = null
                pendingSeekMs = d.atMs
                jumpTo(other)
            }
        }
    }

    private fun releaseDoze() {
        val url = dozeHoldFor ?: return
        dozeHoldFor = null
        if (current?.url == url) player.playWhenReady = true
    }

    // ── "Still watching?" (R1-03, P53) ──

    /** The question is up, for this item (the one that just ended); null: it isn't. */
    private var stillWatchingFor: String? = null
    private var stillWatchingTimer: PlayerCountdown? = null
    /** The touch state when it was asked: no answer is a doze, even after a stray touch on the card. */
    private var stillWatchingSnapshot: TouchSnapshot? = null

    private class TouchSnapshot(val ended: List<String>, val lastTouchAt: Long, val url: String?, val posMs: Long)

    /** Asked at this end: switched on, full screen, and nobody has touched it for long enough. */
    private fun stillWatchingDue(endedBefore: Int): Boolean =
        settings.askStillWatching && !isInPip() &&
            BedtimeController.askStillWatching(endedBefore, lastTouchAt, System.currentTimeMillis())

    /**
     * "Still watching <Show>?" with the next episode's name, Continue and Stop, and a minute's bar.
     * Nothing plays and the next source isn't looked for while it's up; no answer is goodnight.
     */
    private fun showStillWatching() {
        val ch = current ?: return
        stillWatchingFor = ch.url
        stillWatchingSnapshot = TouchSnapshot(endedUntouched.toList(), lastTouchAt, touchUrl, touchPosMs)
        // Asked at the credits (the countdown): the credits wait too.
        player.playWhenReady = false
        cancelUpNextCountdown()
        upNextCard?.hide(animate = false)
        hideSkipPill()
        if (sheet.isOpen) sheet.close(notify = false)
        if (::drawer.isInitialized && drawer.isOpen) drawer.close()
        setControlsVisible(false)
        val show = queueItems.getOrNull(index)?.takeIf { it.url == ch.url }?.subtitle
            ?.takeIf { " · " in it }?.substringBeforeLast(" · ")?.takeIf { it.isNotBlank() } ?: ch.name
        val next = channels.getOrNull(index + 1)
        val nextName = next?.let { n ->
            val item = queueItems.getOrNull(index + 1)?.takeIf { it.url == n.url }
            val title = episodeTitle(item?.title ?: n.name)
            episodeNumbers(n.url, item)?.let { (season, episode) -> getString(R.string.r1_player_up_next_title, episodeLabel(season, episode), title) } ?: title
        }
        overlays.stillWatching = StillWatchingUi(
            getString(R.string.r1_player_still_watching_title, com.fahadali.lumora.ui.common.Titles.clean(show)),
            nextName?.let { getString(R.string.r1_player_still_watching_next, it) },
        )
        restartStillWatchingTimer()
    }

    /** A minute to answer, from now (the bar shows it; the clock, not the bar, decides). */
    private fun restartStillWatchingTimer() {
        stopStillWatchingTimer()
        stillWatchingTimer = PlayerCountdown(handler, BedtimeController.STILL_WATCHING_ANSWER_MS) { stillWatchingTimedOut() }.also { it.run() }
        overlays.stillWatching?.timer = TimerBar(0f, BedtimeController.STILL_WATCHING_ANSWER_MS)
    }

    private fun stopStillWatchingTimer() {
        stillWatchingTimer?.cancel()
        stillWatchingTimer = null
        overlays.stillWatching?.timer = null
    }

    private fun stillWatchingContinue() {
        if (stillWatchingFor == null) return
        endStillWatching()
        zap(1)
    }

    private fun stillWatchingStop() {
        if (stillWatchingFor == null) return
        endStillWatching()
        finish()
    }

    /** No answer: asleep. Paused where it is, the doze remembered, and closed (as Bedtime does). */
    private fun stillWatchingTimedOut() {
        if (stillWatchingFor == null || isFinishing) return
        val snap = stillWatchingSnapshot
        endStillWatching()
        // The touch state from when it was asked: a stray touch on the card doesn't make it awake.
        if (snap != null) {
            endedUntouched.clear()
            endedUntouched += snap.ended
            lastTouchAt = snap.lastTouchAt
            touchUrl = snap.url
            touchPosMs = snap.posMs
        }
        goodnight()
    }

    private fun endStillWatching() {
        if (stillWatchingFor == null) return
        stillWatchingFor = null
        stillWatchingSnapshot = null
        stopStillWatchingTimer()
        overlays.stillWatching = null
        overlays.stillWatchingFocused = false
    }

    // ── The kids' nightly limit (Settings › Parental controls › Bedtime) ──

    private fun isEpisode(ch: ChannelEntity) = Stremio.parseKey(ch.url)?.first == Stremio.TYPE_SERIES || "/series/" in ch.url

    /** This profile's episodes tonight are used up (this one not among them); else it's counted. */
    private fun nightLimitReached(ch: ChannelEntity): Boolean {
        if (!queueMode || !isEpisode(ch)) return false
        val owner = owner(ch)
        val limit = settings.prefs.getString("nightly_limit_$owner", "0")?.toIntOrNull() ?: 0
        val now = System.currentTimeMillis()
        if (limit <= 0 || !BedtimeController.isNight(now)) return false
        val night = BedtimeController.nightOf(now)
        val key = "nightly_episodes_$owner"
        val tonight = BedtimeController.tonight(settings.prefs.getString(key, null), night)
        if (ch.url in tonight) return false
        if (tonight.size >= limit) return true
        settings.prefs.edit().putString(key, BedtimeController.store(night, tonight + ch.url)).apply()
        return false
    }

    /** Past the limit after the PIN (or "Watch anyway" with no PIN set): this one counts too. */
    private fun allowTonight() {
        val url = nightHoldFor ?: return
        val ch = current?.takeIf { it.url == url }
        if (ch != null) {
            val owner = owner(ch)
            val night = BedtimeController.nightOf(System.currentTimeMillis())
            val key = "nightly_episodes_$owner"
            val tonight = BedtimeController.tonight(settings.prefs.getString(key, null), night)
            if (url !in tonight) settings.prefs.edit().putString(key, BedtimeController.store(night, tonight + url)).apply()
        }
        nightHoldFor = null
        hideTonightCard()
        if (ch != null) player.playWhenReady = true
    }

    /** "That's all for tonight": a calm card over everything (the overlay's); Close, or the PIN to watch on. */
    private fun showTonightCard(ch: ChannelEntity) {
        nightHoldFor = ch.url
        val limit = settings.prefs.getString("nightly_limit_${owner(ch)}", "0")?.toIntOrNull() ?: 0
        overlays.tonight = TonightUi(limit, com.fahadali.lumora.data.ParentalPin(this).isSet)
    }

    /**
     * The card's second button: the parental PIN (the kit's fold-safe dialog; it answers through
     * PinDialog's fragment result with [PIN_TONIGHT], onCreate's listener), or, with no PIN set,
     * "Watch anyway" at once.
     */
    private fun tonightWatch() {
        val t = overlays.tonight ?: return
        if (!t.pinSet) {
            allowTonight()
            return
        }
        if (supportFragmentManager.isStateSaved) return
        com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment.show(
            supportFragmentManager,
            com.fahadali.lumora.ui.settings.PinDialog.newInstance(com.fahadali.lumora.ui.settings.PinDialog.MODE_UNLOCK, PIN_TONIGHT),
            com.fahadali.lumora.ui.settings.PinDialog.TAG,
        )
    }

    private fun hideTonightCard() {
        overlays.tonight = null
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::sound.isInitialized) evenSound.stop()
        otherSound.stop()
        mediaSession?.release()
        mediaSession = null
        tallyClock.stop()
        player.release()
        // A closed picture-in-picture never came through onStop's way out.
        liveHold.leave()
        ownLook.release()
        // Leaving the player: the stream lets go of its torrent. Unconditionally — the old check
        // only looked at the sources we had picked, so a torrent that was still resolving (or one
        // started for a source later replaced) carried on downloading. libtorrent keeps ONE handle
        // per infohash, shared by the stream and the downloads of that pack (W6-DLFIX,
        // TorrentOwners): a handle the stream made in the cache goes with its data; one a download
        // holds keeps running for the download (only the stream's urgency goes, its files stay).
        if (isFinishing) app.torrentsIfStarted?.stop()
        super.onDestroy()
    }

    companion object {
        /** A server's way of saying a link is dead (debrid links expire). */
        private val EXPIRED_CODES = setOf(401, 403, 404, 410)
        /** Error clips in a row before the sources are shown instead of trying the next one. */
        private const val MAX_CLIP_SKIPS = 3
        /** A source found ahead for the next episode is used only this soon (debrid links expire). */
        private const val PRELOAD_FRESH_MS = 5 * 60_000L
        /** "This phone can't play this format". */
        private val FORMAT_ERRORS = setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        )
        /** R2-08: the Sources panel's re-rank at most this often, and its search field past this many sources. */
        private const val SOURCES_BATCH_MS = 220L
        /** The Sources panel's own rows and chips (a source's key is its StreamItem.key()). */
        private const val ROW_RESORT = "r2p:resort"
        private const val ROW_HIDDEN = "r2p:hidden"
        private const val ROW_PLACEHOLDER = "r2p:placeholder:"
        private const val ROW_NO_MATCH = "r2p:no-match"
        private const val ROW_END = "r2p:end"
        private const val ROW_PARTIAL = "r2p:partial"
        private const val CHIP_ALL = "r2p:all"
        private const val CHIP_ADDON = "r2p:addon:"
        private const val CHIP_QUALITY = "r2p:quality:"
        /** The no-source card waits this long at most for the show's meta (is the episode out yet?). */
        private const val NO_SOURCE_META_WAIT_MS = 1_500L
        /** The Subtitles pill's chips, and the online rows in your language it lists. */
        private const val ONLINE_SUB_ROWS = 40
        /** Post-play: the picks get this long before the card shows without them; it stays this long at the end. */
        private const val POST_PLAY_WAIT_MS = 2_500L
        private const val POST_PLAY_HOLD_MS = 2 * 60_000L
        private const val POST_PLAY_MARGIN_DP = 16
        /** The seek bar's right-hand label shows the time left (a tap there switches). */
        private const val KEY_TIME_LEFT = "player_time_left"
        /** Up next with known credits: from their start, this long to the next episode (R1-03). */
        private const val UP_NEXT_COUNTDOWN_MS = 10_000L
        /** Known credits are believed when they start in the last 30%. */
        private const val CREDITS_FROM = 0.7
        /** The Up next card's margin from the bottom / end, its narrowest beside the centre row, and its full height. */
        private const val UP_NEXT_MARGIN_DP = 24
        private const val UP_NEXT_MIN_W_DP = 240
        private const val UP_NEXT_FULL_H_DP = 150
        /** The centre row: 64 + 48 + 80 + 48 + 64 (player/controls: the sides 120dp from the centre). */
        private const val CENTRE_ROW_DP = 304
        /** With keys, focus goes back to an action this long after what it opened closed (the controls are back by then). */
        private const val FOCUS_BACK_MS = 300L
        /** The last lines said sit this far above the controls' seek row. */
        private const val SAID_GAP_DP = 10
        /** "What was that?" follows playback this often while it catches up. */
        private const val WWT_TICK_MS = 200L
        /** The tabletop deck's scrubber follows the player this often. */
        private const val DECK_TICK_MS = 500L
        /** A film's "scene after the credits" is said this soon after they start (not if they're skipped into). */
        private const val SCENE_NOTICE_WINDOW_MS = 60_000L
        /** "S38 E4 comes out Mon 26 Oct" is up this long before the player closes. */
        private const val COMES_OUT_SHOWN_MS = 4_000L
        /** Seeks the same way this soon after the last add up on the ripple. */
        private const val SEEK_STREAK_MS = 900L
        /** Next episode shows during the (estimated) end credits: between these bounds. */
        private const val NEXT_OFFER_MIN_MS = 45_000L
        /** Guessed credits: Up next counts down over the last seconds when autoplay is on. */
        private const val NEXT_COUNTDOWN_S = 15
        private const val NEXT_OFFER_MAX_MS = 150_000L
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val EXTRA_CHANNEL_ID = "channel_id"
        private const val EXTRA_GROUP = "group"
        private const val EXTRA_FAVORITES = "favorites"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_QUEUE_URLS = "queue_urls"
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
        private const val EXTRA_SHUFFLED = "queue_shuffled"
        private const val EXTRA_RESUME = "explicit_resume"
        private const val EXTRA_START_INDEX = "start_index"
        private const val EXTRA_FRESH = "fresh_pick"
        private const val EXTRA_QUEUE_POSTERS = "queue_posters"
        private const val EXTRA_QUEUE_DETAILS = "queue_details"

        private const val MAX_RETRIES = 3
        /** Video buffered before playback starts (the load control's bufferForPlaybackMs). */
        private const val START_BUFFER_MS = 1_500
        /** Behind live by less than this is not worth a button. */
        private const val LIVE_BEHIND_MS = 5_000L
        private const val COVER_TICK_MS = 250L
        /** Bedtime: a doze is offered for this long; the PIN's purpose for tonight's limit. */
        private const val DOZE_KEEP_MS = 3 * 24 * 60 * 60_000L
        private const val PIN_TONIGHT = "tonight"

        /** Catch-up kit: a resume point this far in gets a recap; the replay chip goes back this far. */
        private const val RECAP_MIN_POSITION_MS = 60_000L
        private const val REPLAY_MS = 120_000L
        /** The pause card's lines: said in the last minute and a half. */
        private const val SAID_WINDOW_MS = 90_000L
        /** Shorter than this (the folded phone on its side): a shorter recap. */
        private const val SHORT_SCREEN_DP = 480
        /** A queued episode's name ("3. Pilot", R.string.episode_n_title): number and title. */
        private val EPISODE_NAME = PlayerRules.EPISODE_NAME
        /** Settings › Playback › Skip intros automatically. */
        const val KEY_SKIP_AUTO = "skip_intros_auto"
        /** An intro is skipped by itself only when it's reached from its start (not seeked into). */
        private const val AUTO_SKIP_WINDOW_MS = 4_000L
        /** Live, buffering this long after it had played: another feed. */
        private const val STALL_MS = 8_000L
        /** Playing well this long: the feeds tried may all be tried again later. */
        private const val GOOD_PLAY_MS = 60_000L
        /** "From the start" once the programme has been on longer than this. */
        private const val LAST_CHANNELS = 10
        private const val FROM_START_AFTER_MS = 3 * 60_000L
        private const val EXTRA_CHANNEL_IDS = "channel_ids"
        /** The unlock button stays this long after a tap on a locked screen. */
        private const val UNLOCK_SHOWN_MS = 3_000L
        /** How long a source that is ready waits for the addons' subtitles to go in with it. */
        private const val AUTO_SUBS_WAIT_MS = 1_500L
        /** And for its first bytes: packed or plain. */
        private const val AUTO_ZIP_WAIT_MS = 2_500L
        /** "What was that?" waits this long for the source before it takes a subtitle by the title alone. */
        private const val SOURCE_WAIT_MS = 30_000L
        /** The film has this much ahead before its link is read for seek pictures too. */
        private const val KEY_OWN_LOOK = "sub_own_look"
        /** A torrent's chapters are only looked for this close to its start (bytes): that part is there already. */
        private const val TORRENT_HEAD = 4L * 1024 * 1024
        /** activity_player.xml: the banner's bottom margin and the level pill's top margin. */
        private const val BANNER_MARGIN_DP = 72
        /** The stand-in poster is blurred to a wash: decoded small (the rows' copy is usually a memory hit). */
        private const val COVER_POSTER_PX = 360
        private const val KEY_BOOST = "player_boost"
        /** Label to exposure gain. */
        private val BOOST_STEPS = listOf("Off" to 1f, "+15%" to 1.15f, "+30%" to 1.3f, "+50%" to 1.5f, "+75%" to 1.75f)
        private const val CONTROLS_TIMEOUT_MS = 4000L
        private const val ZAP_THRESHOLD = 0.2f

        private val HLS_FALLBACK_ERRORS = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        )


        /** An event's feeds (Events now): [channelIds] in order, starting on [channelId]. */
        fun feedsIntent(context: Context, playlistId: Long, channelIds: LongArray, channelId: Long) =
            Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_PLAYLIST_ID, playlistId)
                .putExtra(EXTRA_CHANNEL_ID, channelId)
                .putExtra(EXTRA_CHANNEL_IDS, channelIds)
                .putExtra(EXTRA_KIND, Kind.LIVE)

        fun intent(
            context: Context,
            playlistId: Long,
            channelId: Long,
            kind: String,
            group: String?,
            favoritesOnly: Boolean,
        ) = Intent(context, PlayerActivity::class.java)
            .putExtra(EXTRA_PLAYLIST_ID, playlistId)
            .putExtra(EXTRA_CHANNEL_ID, channelId)
            .putExtra(EXTRA_KIND, kind)
            .putExtra(EXTRA_GROUP, group)
            .putExtra(EXTRA_FAVORITES, favoritesOnly)

        /** Play pasted links (see LinkParser) as a zappable list of live channels. */
        fun linksIntent(context: Context, entries: List<com.fahadali.lumora.data.m3u.M3uEntry>, startIndex: Int = 0) =
            Intent(context, PlayerActivity::class.java)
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
            /** Pick the start item's source afresh (ignore the one remembered for it). */
            fresh: Boolean = false,
            resume: Boolean = false,
            /** [items] are in a random order ("Any episode"). */
            shuffled: Boolean = false,
        ) = Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_SHUFFLED, shuffled)
                .putExtra(EXTRA_FRESH, fresh)
                .putExtra(EXTRA_RESUME, resume)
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
 * What a queue item plays, and what it is kept under (W6-POLISH, root cause 10e), without Android
 * (DownloadFaceRulesTest). A non-Stremio queue item (an IPTV film or episode) whose picked source
 * is a file on the phone (a download) plays that file, while its own url and the queue's profile
 * stay the key of its resume point, tick and Continue watching: it used to be handed over as its
 * file:// url, so it resumed and ticked as a stray file. Stremio items resolve their pick
 * themselves; live channels, links and online IPTV play their own url.
 */
internal object QueuePlay {
    /** A file on the phone (Downloads' own source, or a file / content url), not a link. */
    fun isLocal(s: StreamItem): Boolean = s.addonName == "Downloads" ||
        s.url?.let { it.startsWith("file:") || it.startsWith("content:") || it.startsWith("/") } == true

    /** The file [url]'s item plays instead of [url] (null: its own url). [queueMode]: a film / episodes queue. */
    fun localFile(queueMode: Boolean, url: String, pick: StreamItem?): String? =
        pick?.takeIf { queueMode && !url.startsWith("stremio:") && isLocal(it) }?.url?.takeIf { it.isNotBlank() }

    /** What [url]'s item plays, and the key and profile its progress and tick are kept under. */
    data class Target(val plays: String, val key: String, val playlistId: Long)

    fun target(queueMode: Boolean, url: String, playlistId: Long, pick: StreamItem?): Target =
        Target(localFile(queueMode, url, pick) ?: url, url, playlistId)

    /**
     * Whether a lone episode ([url]) may grow into its whole show's queue (expandSeason). A
     * downloaded IPTV one (its pick a file on the phone) may not: its url now matches the show's,
     * and grown into the show's online urls, Next and autoplay streamed the provider's copy of the
     * episodes after it even when they were downloaded too, on mobile data as well. It plays
     * alone (as it did under its file url), or in the run of downloaded episodes it was handed
     * (Downloads' Play, the title page). Stremio items keep their own rule.
     */
    fun mayGrowOnline(queueMode: Boolean, url: String, pick: StreamItem?): Boolean = localFile(queueMode, url, pick) == null

    /**
     * What a rebuild of [ch]'s source (the subtitles: a file from the phone, an online match, the
     * sync) is made from: a Stremio title's [resolved] stream, as before; a downloaded IPTV title's
     * file, as [target] played it (its item keeps the online url as its key: rebuilt from that, it
     * switched from the file to streaming, or failed offline); anything else, [ch] itself.
     */
    fun rebuildSource(queueMode: Boolean, ch: ChannelEntity, resolved: ChannelEntity?, pick: StreamItem?): ChannelEntity {
        if (ch.url.startsWith("stremio:")) return resolved ?: ch
        val file = localFile(queueMode, ch.url, pick) ?: return ch
        return resolved?.takeIf { it.url == file } ?: ch.copy(url = file)
    }
}
