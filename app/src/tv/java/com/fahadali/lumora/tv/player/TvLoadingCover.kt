package com.fahadali.lumora.tv.player

import android.view.View
import androidx.core.view.isVisible
import coil3.dispose
import coil3.load
import coil3.size.Precision
import coil3.size.Scale
import com.fahadali.lumora.databinding.ActivityTvPlayerBinding
import com.fahadali.lumora.tv.TvBackdrop
import com.fahadali.lumora.tv.TvFocus
import com.fahadali.lumora.tv.TvSources
import com.fahadali.lumora.ui.common.Motion

/**
 * The TV player's loading cover (R1-04, T37), instead of black + a spinner while a film / episode
 * starts: its backdrop, its logo (else its name), the episode line, a staged status ("Asking addons…
 * 3 of 5", "1080p · Torrentio", torrent peers) and a thin track that fills as the source is found
 * and the stream buffers, with Choose source / Cancel pills the remote lands on.
 *
 * Drawn the TV way: the backdrop's scrims are baked into the picture ([TvBackdrop]), so the whole
 * cover is one picture layer plus a little text, no gradients on top. One [TvBackdrop] for the
 * player's life; its picture is let go each time the cover goes. The same title's next cover (the
 * next episode, another source) keeps its art: same backdrop (baked again from TvBackdrop's copy),
 * same logo, no swap.
 *
 * The player decides when it is up ([TvPlayerActivity.play]) and when it goes (its own stream READY,
 * or an error); this class only draws it.
 */
class TvLoadingCover(private val b: ActivityTvPlayerBinding) {

    private val root = b.loadingCover
    private var art: TvBackdrop? = null
    private fun art(): TvBackdrop = art ?: TvBackdrop(b.coverArt, dim = DIM).also { art = it }

    /** The title the art is for ("series:tt123"); null: a link / channel with no art. */
    var artKey: String? = null
        private set

    /** First good artwork wins (a later answer never swaps what is up). */
    var backdropUrl: String? = null
        private set
    var logoUrl: String? = null
        private set
    private var logoShown = false

    /** Up (false as soon as it starts to fade away). */
    var isUp = false
        private set

    /** How far the track is filled (0..1); only grows. */
    var filled = 0f
        private set

    val chooseButton: View get() = b.btnCoverSource
    val cancelButton: View get() = b.btnCoverCancel

    init {
        TvFocus.pill(b.btnCoverSource)
        TvFocus.pill(b.btnCoverCancel)
    }

    /**
     * Up for a title. [key]: its art key (another key starts the art over; the same keeps it).
     * [title]: the film / show; [episode]: the episode line (null for a film). [chooser]: Choose
     * source and Cancel are offered (Stremio titles: their search can take a while). An IPTV film
     * starts at once and shows no pills, so a reflex OK never quits it (Back still leaves).
     */
    fun show(key: String?, title: String, episode: String?, chooser: Boolean) {
        root.animate().cancel()
        root.alpha = 1f
        root.isVisible = true
        isUp = true
        // Opaque from the first frame (the page colour until a picture is in): the last frame of
        // what played before stays on the video surface under it.
        art()
        if (key == null || key != artKey) resetArt(key)
        // Same title: its picture was let go when the cover last went; back from the baked copy.
        else backdropUrl?.let { art().show(it) }
        b.coverTitle.text = title
        b.coverTitle.isVisible = !logoShown
        b.coverLogo.contentDescription = title
        b.coverEpisode.text = episode.orEmpty()
        b.coverEpisode.isVisible = !episode.isNullOrBlank()
        status(null)
        filled = 0f
        b.coverTrack.setProgress(0, false)
        // Choose source / Cancel only when the search takes a while: a quick start goes straight
        // from the title to the picture, no buttons flashing by (Back always leaves).
        chooserWanted = chooser
        root.removeCallbacks(showButtons)
        b.coverButtons.animate().cancel()
        b.coverButtons.isVisible = false
        if (chooser) root.postDelayed(showButtons, BUTTONS_AFTER_MS)
    }

    private var chooserWanted = false
    private val showButtons = Runnable {
        if (!isUp || !chooserWanted || b.coverButtons.isVisible) return@Runnable
        b.coverButtons.alpha = 0f
        b.coverButtons.isVisible = true
        b.coverButtons.animate().alpha(1f).setDuration(BUTTONS_FADE_MS).start()
        focus()
    }

    private fun resetArt(key: String?) {
        artKey = key
        backdropUrl = null
        logoUrl = null
        logoShown = false
        art?.show(null)
        b.coverLogo.animate().cancel()
        b.coverLogo.dispose()
        b.coverLogo.setImageDrawable(null)
        b.coverLogo.isVisible = false
    }

    /** The title's backdrop and logo for [key] (ignored when the cover has moved on to another title). */
    fun setArt(key: String?, backdrop: String?, logo: String?) {
        if (key != artKey) return
        if (backdropUrl == null && !backdrop.isNullOrBlank()) {
            backdropUrl = backdrop
            if (isUp) art().show(backdrop)
        }
        if (logoUrl == null && !logo.isNullOrBlank()) {
            logoUrl = logo
            // Bounded like every logo (TMDB "original" logos decode to ~19 MB).
            b.coverLogo.load(logo) {
                size(LOGO_W, LOGO_H)
                scale(Scale.FIT)
                precision(Precision.INEXACT)
                listener(onSuccess = { _, _ -> if (logoUrl == logo && artKey == key) showLogo() })
            }
        }
    }

    private fun showLogo() {
        logoShown = true
        val l = b.coverLogo
        if (!l.isVisible) {
            l.alpha = 0f
            l.isVisible = true
            l.animate().alpha(1f).setDuration(200).start()
        }
        b.coverTitle.isVisible = false
    }

    /** The status line under the episode (empty: none). */
    fun status(text: CharSequence?) {
        b.coverStatus.text = text ?: ""
        b.coverStatus.visibility = if (text.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
    }

    /** Fills the track to [p] (0..1); never back (torrent and buffer numbers can step back). */
    fun progress(p: Float) {
        if (!isUp || p <= filled) return
        filled = p.coerceAtMost(1f)
        b.coverTrack.setProgress((filled * 1000).toInt(), true)
    }

    /** The remote on its first pill (posted: never from inside a focus or layout callback). */
    fun focus() {
        root.post {
            if (!isUp || !b.coverButtons.isVisible) return@post
            if (!b.coverButtons.hasFocus()) b.btnCoverSource.requestFocus()
        }
    }

    /** What the Sources page shows at its top: this cover's art and words. */
    fun look(poster: String?): TvSources.Look = TvSources.Look(
        b.coverTitle.text?.toString().orEmpty(),
        b.coverEpisode.text?.toString()?.takeIf { it.isNotBlank() },
        backdropUrl, logoUrl, poster,
    )

    /** Down: [fade] (~200 ms, on a layer) once the stream is ready, at once otherwise. */
    fun hide(fade: Boolean) {
        if (!isUp) return
        isUp = false
        root.animate().cancel()
        if (fade && root.isShown) {
            b.coverTrack.setProgress(1000, true)
            root.animate().alpha(0f).setDuration(FADE_MS).setInterpolator(Motion.STANDARD).withLayer()
                .withEndAction { gone() }.start()
        } else gone()
    }

    private fun gone() {
        root.removeCallbacks(showButtons)
        root.isVisible = false
        root.alpha = 1f
        // The picture goes with it (a 1280x720 bitmap); the same title's next cover bakes it back.
        art?.show(null)
    }

    private companion object {
        /** Choose source / Cancel come up only after this long without a picture. */
        const val BUTTONS_AFTER_MS = 5_000L
        const val BUTTONS_FADE_MS = 240L
        /** A touch darker than the pages' backdrop: the text sits low on it. */
        const val DIM = 0.12f
        const val FADE_MS = 200L
        const val LOGO_W = 1280
        const val LOGO_H = 480
    }
}
