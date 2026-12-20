package com.fahadali.lumora.tv.player

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession

/**
 * The TV player's MediaSession (R3-11, T53), like the phone's: Google Assistant ("pause", "next
 * episode"), the TV's own media controls, a Bluetooth remote or a headset reach the app that owns a
 * session. Without one they went wherever Android last had a session.
 *
 * The session talks to a [ForwardingPlayer] over the player: Next / Previous are offered only when
 * there is somewhere to go ([canGo]: a channel list wraps, an episode queue stops at its ends) and
 * go through the player's own zap ([go]), so "next" changes episode or channel instead of doing
 * nothing. Every command counts as someone being there ([onUserAction]: "Are you still watching?"
 * counts it as a key), and play while a start is held ([onPlayRequest] true: Still watching's
 * Continue took it) never bypasses the hold.
 *
 * The keys of the remote in the player's own window reach TvPlayerActivity.onKeyDown first; only what
 * the player leaves (and everything from outside the window) comes here.
 *
 * Create it once the player is READY; [release] it BEFORE the player (onDestroy, and onStop when
 * finishing). Safe to release twice. A session that can't be made (another with the same id still
 * alive) is simply not there: the player works as before.
 */
@OptIn(UnstableApi::class)
class TvMediaSession(
    private val activity: Activity,
    player: Player,
    private val canGo: (delta: Int) -> Boolean,
    private val go: (delta: Int) -> Unit,
    private val onUserAction: () -> Unit,
    private val onPlayRequest: () -> Boolean,
) {
    /** What the session shows for what's playing ([setMetadata]); null: the player's own. */
    private var metadata: MediaMetadata? = null

    private val forwarding: Player = object : ForwardingPlayer(player) {
        private fun Player.Commands.Builder.toggle(command: Int, available: Boolean) =
            if (available) add(command) else remove(command)

        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon()
                .toggle(Player.COMMAND_SEEK_TO_NEXT, canGo(1))
                .toggle(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, canGo(1))
                .toggle(Player.COMMAND_SEEK_TO_PREVIOUS, canGo(-1))
                .toggle(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, canGo(-1))
                .build()

        // ForwardingPlayer asks the wrapped player here, which knows nothing of the queue.
        override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)

        override fun getMediaMetadata(): MediaMetadata = metadata ?: super.getMediaMetadata()

        override fun hasNextMediaItem() = canGo(1)
        override fun hasPreviousMediaItem() = canGo(-1)

        override fun play() {
            onUserAction()
            if (!onPlayRequest()) super.play()
        }

        override fun pause() {
            onUserAction()
            super.pause()
        }

        // "Stop" (the Assistant, a remote's stop key): paused where it is. A stopped player has no
        // stream to come back to (the screen would sit on the spinner until a retry).
        override fun stop() {
            onUserAction()
            super.pause()
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            onUserAction()
            if (playWhenReady && onPlayRequest()) return
            super.setPlayWhenReady(playWhenReady)
        }

        override fun seekTo(positionMs: Long) {
            onUserAction()
            super.seekTo(positionMs)
        }

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            onUserAction()
            super.seekTo(mediaItemIndex, positionMs)
        }

        override fun seekToDefaultPosition() {
            onUserAction()
            super.seekToDefaultPosition()
        }

        override fun seekToDefaultPosition(mediaItemIndex: Int) {
            onUserAction()
            super.seekToDefaultPosition(mediaItemIndex)
        }

        override fun seekBack() {
            onUserAction()
            super.seekBack()
        }

        override fun seekForward() {
            onUserAction()
            super.seekForward()
        }

        override fun seekToNext() = step(1)
        override fun seekToNextMediaItem() = step(1)
        override fun seekToPrevious() = step(-1)
        override fun seekToPreviousMediaItem() = step(-1)

        private fun step(delta: Int) {
            onUserAction()
            if (canGo(delta)) go(delta)
        }
    }

    private var session: MediaSession? = try {
        MediaSession.Builder(activity, forwarding)
            // One per player screen (a new one can start before the old one's onDestroy).
            .setId("lumora-tv-player-${System.identityHashCode(activity)}")
            .setSessionActivity(
                PendingIntent.getActivity(
                    activity, 0,
                    Intent(activity, activity.javaClass).setAction(ACTION_SHOW).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            .build()
    } catch (e: Exception) {
        android.util.Log.w("Lumora-Player", "no media session on TV", e)
        null
    }

    /** The session is there (it could be made). */
    val isActive: Boolean get() = session != null

    /**
     * What the TV's media controls and the Assistant show: [title], [subtitle] under it, [artwork].
     * Set it just BEFORE the item's media source, so the player's own metadata change makes the
     * session read it back.
     */
    fun setMetadata(title: CharSequence?, subtitle: CharSequence?, artwork: String?) {
        metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(subtitle?.takeIf { it.isNotBlank() })
            .setArtworkUri(artwork?.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .build()
    }

    /** Before the player is released. Safe twice. */
    fun release() {
        session?.release()
        session = null
    }

    companion object {
        /**
         * The session's own intent (the TV's "now playing" tapped): brings the player to the front;
         * TvPlayerActivity.onNewIntent leaves what is playing alone for it.
         */
        const val ACTION_SHOW = "com.fahadali.lumora.tv.player.SHOW"
    }
}
