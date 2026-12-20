package com.fahadali.lumora.player.cast

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.LumoraLightTheme
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Lumora's Cast remote (Google's expanded controller replaced; Material 3 Expressive in Compose:
 * [CastRemoteScreen]). The phone player, the Cast notification and the TV player open it.
 *
 * Everything mirrors the TV: the state is read from the session's [RemoteMediaClient] (its
 * Callback for status and metadata, a ProgressListener for the position) between onStart and
 * onStop, and read again on every start, so a recreate (a fold: the page is portrait with no
 * configChanges) or a return shows what the TV is doing now. UIMediaController's View binders
 * can't drive Compose, so the remote reads the client itself.
 *
 * Colours: the title's palette, PaletteStore's when it has it, else read once from the picture
 * in Coil's cache once it is on screen (PaletteStore.of: network off; first palette shown wins).
 * Disconnected or nothing loaded, the last title's colours stay (the page never changes identity
 * between states); no title yet, the neutral scheme. A plain page, no breathing field. Keys: the first D-pad press goes to play / pause.
 */
class CastRemoteActivity : AppCompatActivity(), CastRemoteActions {

    internal val ui = CastRemoteUi()

    private var session: CastSession? = null
    private var client: RemoteMediaClient? = null

    /** The stream whose palette was looked up, and whether one was found (first palette shown wins). */
    private var paletteFor: String? = null
    private var paletteFound = false
    /** Reading the palette from the picture in Coil's cache (once per stream). */
    private var paletteJob: Job? = null

    private val media = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = refresh()
        override fun onMetadataUpdated() = refresh()
    }

    private val progress = RemoteMediaClient.ProgressListener { position, duration -> ui.progress(position, duration) }

    private val sessions = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(s: CastSession, id: String) = attach(s)
        override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = attach(s)
        override fun onSessionEnded(s: CastSession, error: Int) = attach(null)
        override fun onSessionSuspended(s: CastSession, reason: Int) = attach(null)
        override fun onSessionStarting(s: CastSession) = Unit
        override fun onSessionStartFailed(s: CastSession, error: Int) = Unit
        override fun onSessionEnding(s: CastSession) = Unit
        override fun onSessionResuming(s: CastSession, id: String) = Unit
        override fun onSessionResumeFailed(s: CastSession, error: Int) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Opened from the Cast notification in a fresh process: yesterday's palettes from disk.
        PaletteStore.preload(this)
        // A recreate snaps back to the title's colours at once.
        LumenHost.of(this).restore(savedInstanceState)
        // No title colour (disconnected, nothing playing, art not known yet): Lumora's own light,
        // never the hue-free graphite (a grey badge, grey glow and grey Close, round 3 critics).
        // With a title colour LumoraLightTheme is a no-op and the title's scheme stays.
        setContent { LumoraTheme { LumoraLightTheme { CastRemoteScreen(ui, this) } } }
    }

    override fun onStart() {
        super.onStart()
        val manager = Casting.context(this)?.sessionManager
        manager?.addSessionManagerListener(sessions, CastSession::class.java)
        attach(manager?.currentCastSession)
    }

    override fun onStop() {
        Casting.context(this)?.sessionManager?.removeSessionManagerListener(sessions, CastSession::class.java)
        // Nothing listens while the page is away; onStart reads the TV again.
        listenTo(null)
        session = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        LumenHost.of(this).save(outState)
    }

    /**
     * Keys: with nothing on the page focused yet, the first D-pad / arrow / OK press puts the focus
     * on play / pause (and does nothing else). Then Compose moves it.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode in NAV_KEYS && !ui.focusInside && ui.playPlaced) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) ui.focusAsk++
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // A TV (or keys already in use): play / pause has the focus from the start.
        if (hasFocus && !window.decorView.isInTouchMode && !ui.focusInside) ui.focusAsk++
    }

    // ── The session ──

    private fun attach(s: CastSession?) {
        val connected = s?.takeIf { it.isConnected }
        session = connected
        listenTo(connected?.remoteMediaClient)
        refresh()
    }

    private fun listenTo(c: RemoteMediaClient?) {
        if (c === client) return
        client?.let {
            it.unregisterCallback(media)
            it.removeProgressListener(progress)
        }
        client = c
        c?.registerCallback(media)
        c?.addProgressListener(progress, PROGRESS_MS)
    }

    /** What the TV is doing now, into the page (and its palette when it is known). */
    private fun refresh() {
        val s = session
        if (s == null || !s.isConnected) {
            ui.apply(null)
            palette(null)
            return
        }
        val c = client
        val status = c?.mediaStatus
        val now = CastNow.from(
            device = s.castDevice?.friendlyName,
            info = c?.mediaInfo,
            playerState = c?.playerState ?: MediaStatus.PLAYER_STATE_UNKNOWN,
            activeTrackIds = status?.activeTrackIds,
            canPause = status?.isMediaCommandSupported(MediaStatus.COMMAND_PAUSE) ?: true,
            canSeek = status?.isMediaCommandSupported(MediaStatus.COMMAND_SEEK) ?: true,
            live = c?.isLiveStream == true,
            positionMs = c?.approximateStreamPosition ?: 0L,
            durationMs = c?.streamDuration ?: 0L,
            trackName = { n -> getString(R.string.cmv_track, n) },
        )
        ui.apply(now)
        palette(now)
    }

    /**
     * The title's palette from PaletteStore (memory, or the disk file once read), never extracted
     * here. Looked up when the stream changes and again once its picture is up; the first one found
     * stays for that stream.
     */
    private fun palette(now: CastNow?) {
        val host = LumenHost.of(this)
        val id = now?.contentId
        if (id == null) {
            // The last title's colours stay (the disconnected / nothing-loaded page keeps its look).
            paletteJob?.cancel()
            paletteFor = null
            paletteFound = false
            return
        }
        if (id == paletteFor && paletteFound) return
        if (id != paletteFor) {
            paletteJob?.cancel()
            paletteFor = id
            paletteFound = false
        }
        val p = CastPaletteKeys.candidates(id, now.image).firstNotNullOfOrNull { PaletteStore.cached(it) } ?: return
        paletteFound = true
        host.show(p, this, animate = true)
    }

    // ── What the controls do ──

    override fun onBack() = finish()

    override fun onPlayPause() {
        client?.takeIf { it.hasMediaSession() }?.togglePlayback()
    }

    override fun onSkip(forward: Boolean) {
        val c = client ?: return
        val d = c.streamDuration
        val to = c.approximateStreamPosition + if (forward) SKIP_MS else -SKIP_MS
        seekTo(c, if (d > 0) to.coerceIn(0L, d) else to.coerceAtLeast(0L), d)
    }

    override fun onSeek(positionMs: Long) {
        val c = client ?: return
        seekTo(c, positionMs, c.streamDuration)
    }

    private fun seekTo(c: RemoteMediaClient, positionMs: Long, durationMs: Long) {
        c.seek(MediaSeekOptions.Builder().setPosition(positionMs).build())
        // The bar moves now; the TV's next tick confirms it.
        ui.progress(positionMs, durationMs)
    }

    override fun onStopCasting() {
        Motion.confirm(window.decorView)
        runCatching { Casting.context(this)?.sessionManager?.endCurrentSession(true) }
        finish()
    }

    override fun onTrack(text: Boolean, id: Long?) {
        val c = client ?: return
        val tracks = c.mediaInfo?.mediaTracks.orEmpty()
        val type = if (text) MediaTrack.TYPE_TEXT else MediaTrack.TYPE_AUDIO
        // The other kind's tracks stay as they are.
        val keep = (c.mediaStatus?.activeTrackIds ?: LongArray(0)).filter { a -> tracks.firstOrNull { it.id == a }?.type != type }
        c.setActiveMediaTracks((keep + listOfNotNull(id)).toLongArray())
    }

    /**
     * The picture is on screen, so Coil has it: PaletteStore's palette if it has one meanwhile, else
     * read once from that cached picture (never from the network), under the picture's own key.
     */
    override fun onArtShown() {
        if (paletteFound) return
        val now = ui.now
        palette(now)
        if (paletteFound || now == null) return
        val id = now.contentId ?: return
        val image = now.image ?: return
        if (paletteJob?.isActive == true) return
        paletteJob = lifecycleScope.launch {
            val p = PaletteStore.of(this@CastRemoteActivity, PaletteStore.keyFor(image), backdrop = null, poster = image)
            if (p != null && id == paletteFor && !paletteFound) {
                paletteFound = true
                LumenHost.of(this@CastRemoteActivity).show(p, this@CastRemoteActivity, animate = true)
            }
        }
    }

    private companion object {
        const val PROGRESS_MS = 1_000L
        const val SKIP_MS = 10_000L
        val NAV_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_TAB,
        )
    }
}
