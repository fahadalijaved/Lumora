package com.fahadali.lumora.multiview

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.player.StreamSourceFactory
import com.fahadali.lumora.ui.channels.ChannelsActivity
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.LumoraTheme
import kotlinx.coroutines.launch

/**
 * Up to [MAX_TILES] live channels at once. Tap a tile to give it the sound,
 * double-tap to maximise / restore, X to close, + to add another channel.
 *
 * The pictures are PlayerViews (SurfaceViews) in a [TileGridLayout]; everything drawn over them is
 * Material 3 Expressive in Compose ([MultiViewScreen.kt]): each tile's name, sound and close
 * buttons, loading indicator and error card, the glow on the tile with the sound, the "+" slot and
 * the floating toolbar (Back, Add) across the grid's top (lined up with the tiles), which fades out 3.5 s after the
 * last tap (a tap on a tile brings it back), so the tiles keep the whole screen. A plain, always-dark player page; folding and turning are
 * handled in place (configChanges), the grid simply lays the tiles out again.
 *
 * The screen holds ONE audio focus for all its tiles (each player managing its own, four players
 * fought each other and ignored other apps): music starting elsewhere pauses it, a call or a
 * navigation prompt ducks it, unplugging headphones pauses it.
 */
@OptIn(UnstableApi::class)
class MultiViewActivity : AppCompatActivity() {

    private class Tile(
        val view: FrameLayout,
        val ui: MultiViewTileUi,
        val channel: ChannelEntity,
        val player: ExoPlayer,
        val sound: com.fahadali.lumora.player.EvenSound.Output,
        var retries: Int = 0,
    )

    private val evenSound by lazy { com.fahadali.lumora.player.EvenSound(this).also { it.start() } }

    private lateinit var grid: TileGridLayout
    private lateinit var sources: StreamSourceFactory
    private val repo by lazy { app.repository }
    private val handler = Handler(Looper.getMainLooper())

    private val bar = MultiViewBarUi()
    /** Where the tile with the sound is: the page behind the grid lights around it. */
    private val light = MultiViewLight()
    private val tiles = mutableListOf<Tile>()
    private var addSlot: ComposeView? = null
    private var audioIndex = 0
    private var maximized: Int? = null
    private var playlistId = -1L
    private var userAgent: String? = null
    private var maxConnections: Int? = null

    /** The toolbar fades out [BAR_HIDE_MS] after the last tap (it sits over the grid). */
    private val hideBar = Runnable { bar.shown = false }

    private val audio by lazy { getSystemService(android.media.AudioManager::class.java) }
    /** Another app took the sound for a while (a call, a notification): playing again when it's back. */
    private var lostTransiently = false
    /** A navigation prompt or a notification sound: quieter, not stopped. */
    private var ducked = false

    private val focusRequest by lazy {
        android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    android.media.AudioManager.AUDIOFOCUS_GAIN -> {
                        ducked = false
                        applyAudio()
                        if (lostTransiently) { lostTransiently = false; playVisible() }
                    }
                    android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { ducked = true; applyAudio() }
                    android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { lostTransiently = true; pauseAll() }
                    // Music started in another app: stop, and don't start again by ourselves.
                    android.media.AudioManager.AUDIOFOCUS_LOSS -> { lostTransiently = false; pauseAll() }
                }
            }
            .build()
    }

    /** Headphones unplugged / Bluetooth gone: the sound would jump to the speaker. */
    private val noisy = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY) pauseAll()
        }
    }
    private var noisyRegistered = false

    private fun pauseAll() = tiles.forEach { it.player.pause() }

    /** Every tile on screen plays (one maximised: only that one; live streams rejoin the edge). */
    private fun playVisible() {
        val m = maximized
        tiles.forEachIndexed { i, t ->
            if (m == null || m == i) {
                if (!t.player.isPlaying && t.player.playbackState != Player.STATE_IDLE) t.player.seekToDefaultPosition()
                t.player.play()
            } else t.player.pause()
        }
    }

    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getLongExtra(ChannelsActivity.RESULT_CHANNEL_ID, -1) ?: -1
        if (id >= 0) lifecycleScope.launch { addChannel(id) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val gap = (TILE_GAP_DP * resources.displayMetrics.density).toInt()
        grid = TileGridLayout(this).apply { setPadding(gap, gap, gap, gap) }
        val toolbar = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { LumoraTheme { MultiViewToolbar(bar, edge = TILE_GAP_DP.dp, onBack = ::finish, onAdd = ::addFromBar) } }
        }
        // The page behind the tiles: the theme's dark container (the tiles are black cards on it).
        val page = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { LumoraTheme { MultiViewPage(light) } }
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            keepScreenOn = true
            addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(
                toolbar,
                // The grid's width: the toolbar lines up with the tiles' edges (MultiViewToolbar).
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.TOP,
                ),
            )
        }
        // After every grid layout (a tile added, closed, maximised, a fold): the halo follows its tile.
        grid.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateLight() }
        // Tiles narrower than the window (16:9 cells, centred): the toolbar's ends follow the block's.
        grid.onBlockInset = { inset -> toolbar.setPadding(inset, 0, inset, 0) }
        setContentView(root)
        enterImmersive()
        // The gesture bar stays (one swipe exits), so keep tile controls clear of it and the cutout.
        // (The grid is a View: the toolbar's ComposeView reads its insets in Compose.)
        // The toolbar floats over the grid (and hides), so the grid's top is only the cut-out's.
        ViewCompat.setOnApplyWindowInsetsListener(grid) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left + gap, bars.top + gap, bars.right + gap, bars.bottom + gap)
            insets
        }
        sources = StreamSourceFactory(this, app.http)
        playlistId = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1)
        showBar()

        val ids = savedInstanceState?.getLongArray(STATE_IDS) ?: intent.getLongArrayExtra(EXTRA_CHANNEL_IDS) ?: longArrayOf()
        lifecycleScope.launch {
            repo.getPlaylist(playlistId)?.let {
                userAgent = it.userAgent
                maxConnections = it.maxConnections
            }
            ids.forEach { addChannel(it) }
            refreshAddSlot()
            if (tiles.isEmpty()) openPicker()
        }
    }

    private suspend fun addChannel(channelId: Long) {
        if (tiles.size >= MAX_TILES) return
        val ch = repo.getChannel(channelId) ?: return
        if (tiles.any { it.channel.id == ch.id }) return
        val limit = maxConnections
        if (limit != null && tiles.size + 1 > limit) {
            Hud.show(this, resources.getQuantityString(R.plurals.connection_limit_warning, limit, limit), long = true)
        }

        // Each tile its own Even sound (the setting's mode; live channels levelled).
        val sound = evenSound.output()
        val player = ExoPlayer.Builder(this)
            .setRenderersFactory(
                sound.renderersFactory.setEnableDecoderFallback(true)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON),
            )
            // Smaller buffers: four streams share memory and bandwidth.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 15_000, 1_500, 3_000).build())
            // Media, but the focus is the screen's (one for all the tiles), not each player's.
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                false,
            )
            .build()
        val ui = MultiViewTileUi(ch.name, PaletteStore.keyFor(ch.url), ch.logo)
        // Black behind the picture: a 16:9 stream letterboxed in its cell stays one black card.
        val view = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        val tile = Tile(view, ui, ch, player, sound)
        // The picture: a SurfaceView, fitted, black until the first frame, no controller of its own.
        view.addView(
            PlayerView(this).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                this.player = player
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        view.addView(
            chrome {
                MultiViewTile(
                    ui,
                    object : MultiViewTileActions {
                        override fun onSound() = soundTo(tile)
                        override fun onMaximise() = maximise(tile)
                        override fun onClose() = removeTile(tile)
                        override fun onRetry() = retry(tile)
                    },
                )
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                ui.buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    tile.retries = 0
                    ui.error = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition(); player.prepare()
                } else if (tile.retries++ < 3) {
                    // With the tile as the token: closing it takes its retries with it (they kept
                    // calling prepare() on a released player).
                    handler.postAtTime({ player.prepare() }, tile, android.os.SystemClock.uptimeMillis() + 1500L * tile.retries)
                } else {
                    // Gave up: the error card says so, and its Retry tries again.
                    ui.buffering = false
                    ui.error = true
                }
            }
        })

        player.setMediaSource(sources.create(ch, userAgent))
        sound.play(ch.url, live = true)
        player.prepare()
        player.playWhenReady = true

        tiles += tile
        grid.addView(view, tiles.size - 1)
        if (tiles.size == 1) audioIndex = 0
        applyAudio()
        refreshAddSlot()
    }

    /** A ComposeView for a tile's chrome (the grid pads itself by the insets: it reads none). */
    private fun chrome(content: @androidx.compose.runtime.Composable () -> Unit) = ComposeView(this).apply {
        consumeWindowInsets = false
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
        // A tile is a picture: dark whatever the app's theme (the page and its bar follow the theme).
        setContent { LumoraTheme(dark = true) { content() } }
    }

    /** A tap: this tile's sound; paused by another app taking the sound (or headphones out), it plays again. */
    private fun soundTo(tile: Tile) {
        val i = tiles.indexOf(tile)
        if (i < 0) return
        audioIndex = i
        applyAudio()
        showBar()
        if (tiles.none { it.player.isPlaying }) {
            audio?.requestAudioFocus(focusRequest)
            lostTransiently = false
            playVisible()
        }
    }

    /** A double tap: maximise this tile (it gets the sound), or restore the grid. */
    private fun maximise(tile: Tile) {
        val i = tiles.indexOf(tile)
        if (i < 0) return
        maximized = if (maximized == i) null else i
        audioIndex = i
        applyAudio()
        applyMaximized()
    }

    /** The error card's Retry: try the stream again from scratch. */
    private fun retry(tile: Tile) {
        if (tile !in tiles) return
        tile.retries = 0
        tile.ui.error = false
        tile.ui.buffering = true
        tile.player.prepare()
        tile.player.play()
    }

    private fun removeTile(tile: Tile) {
        val i = tiles.indexOf(tile)
        if (i < 0) return
        handler.removeCallbacksAndMessages(tile)
        tile.player.release()
        evenSound.remove(tile.sound)
        grid.removeView(tile.view)
        tiles.removeAt(i)
        maximized = when (val m = maximized) {
            null, i -> null
            // A tile before the maximised one went: it moved up one.
            else -> if (m > i) m - 1 else m
        }
        audioIndex = audioIndex.coerceAtMost(tiles.lastIndex).coerceAtLeast(0)
        applyAudio()
        applyMaximized()
        refreshAddSlot()
        if (tiles.isEmpty()) finish()
    }

    /**
     * The "+" tile, only where it completes the grid: beside (or under) one tile, and as the fourth
     * cell beside three. With two tiles it would make a 2x2 with an empty quarter (and tall, thin
     * cells on a portrait screen), so the two share the screen and the toolbar's + adds the third.
     * Never while one is maximised.
     */
    private fun refreshAddSlot() {
        bar.canAdd = tiles.size < MAX_TILES
        val want = tiles.size < MAX_TILES && tiles.size != 2 && maximized == null
        val slot = addSlot
        if (want && slot == null) {
            val v = chrome { MultiViewAddSlot(onAdd = ::openPicker) }
            grid.addView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addSlot = v
        } else if (!want && slot != null) {
            grid.removeView(slot)
            addSlot = null
        }
    }

    /** The toolbar's Add: a maximised tile is restored first, so the new one has its place. */
    private fun addFromBar() {
        if (tiles.size >= MAX_TILES) return
        if (maximized != null) {
            maximized = null
            applyMaximized()
        }
        openPicker()
    }

    private fun openPicker() {
        pick.launch(ChannelsActivity.pickIntent(this, playlistId))
    }

    private fun applyAudio() {
        tiles.forEachIndexed { i, t ->
            val active = i == audioIndex
            t.player.volume = if (active) (if (ducked) DUCK_VOLUME else 1f) else 0f
            t.ui.audio = active
            t.ui.marked = active && tiles.size > 1
        }
        updateLight()
    }

    /** The marked tile's bounds for the page's halo (grid and page share the root's origin). */
    private fun updateLight() {
        val v = tiles.firstOrNull { it.ui.marked && it.view.isVisible }?.view
        light.bounds = if (v == null || v.width == 0) null else
            androidx.compose.ui.unit.IntRect(grid.left + v.left, grid.top + v.top, grid.left + v.right, grid.top + v.bottom)
    }

    private fun applyMaximized() {
        val m = maximized
        tiles.forEachIndexed { i, t ->
            val shown = m == null || m == i
            t.view.isVisible = shown
            t.ui.visible = shown
        }
        // Hidden behind a maximised one: paused (they kept decoding three streams nobody saw).
        if (!lostTransiently) playVisible()
        refreshAddSlot()
    }

    /** Shows the toolbar (across the grid's top (lined up with the tiles)) and hides it again [BAR_HIDE_MS] later. */
    private fun showBar() {
        bar.shown = true
        handler.removeCallbacks(hideBar)
        handler.postDelayed(hideBar, BAR_HIDE_MS)
    }

    private fun enterImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        // Hide only the status bar. Hiding the navigation bar too (sticky immersive) made the first
        // back swipe just reveal the bars, so leaving multi-view took two swipes.
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            show(WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            isAppearanceLightNavigationBars = false
        }
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersive()
    }

    override fun onStart() {
        super.onStart()
        audio?.requestAudioFocus(focusRequest)
        if (!noisyRegistered) {
            androidx.core.content.ContextCompat.registerReceiver(
                this, noisy, android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyRegistered = true
        }
        lostTransiently = false
        playVisible()
    }

    override fun onStop() {
        super.onStop()
        pauseAll()
        if (noisyRegistered) {
            runCatching { unregisterReceiver(noisy) }
            noisyRegistered = false
        }
        audio?.abandonAudioFocusRequest(focusRequest)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLongArray(STATE_IDS, tiles.map { it.channel.id }.toLongArray())
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        tiles.forEach { it.player.release() }
        evenSound.stop()
        super.onDestroy()
    }

    /** The tiles' states, in order (screen renders). */
    @VisibleForTesting
    internal fun tileStates(): List<MultiViewTileUi> = tiles.map { it.ui }

    @VisibleForTesting
    internal val barState: MultiViewBarUi get() = bar

    companion object {
        const val MAX_TILES = 4
        /** The active tile while another app's short sound plays over it. */
        private const val DUCK_VOLUME = 0.2f
        private const val TILE_GAP_DP = 8f
        /** How long the toolbar stays after the last tap (the old top bar's 3.5 s). */
        private const val BAR_HIDE_MS = 3500L
        private const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val EXTRA_CHANNEL_IDS = "channel_ids"
        private const val STATE_IDS = "ids"

        fun intent(context: Context, playlistId: Long, channelIds: LongArray = longArrayOf()) =
            Intent(context, MultiViewActivity::class.java)
                .putExtra(EXTRA_PLAYLIST_ID, playlistId)
                .putExtra(EXTRA_CHANNEL_IDS, channelIds)
    }
}
