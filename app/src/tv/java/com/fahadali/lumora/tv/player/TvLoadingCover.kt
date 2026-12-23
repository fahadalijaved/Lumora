package com.fahadali.lumora.tv.player

import android.view.View
import android.widget.FrameLayout
import androidx.core.view.isVisible
import com.fahadali.lumora.databinding.ActivityTvPlayerBinding
import com.fahadali.lumora.tv.fadesWhole
import com.fahadali.lumora.tv.TV_TITLE
import com.fahadali.lumora.tv.TvFilmCard
import com.fahadali.lumora.tv.TvFocus
import com.fahadali.lumora.tv.TvSources

/**
 * The TV player's loading cover (R1-04, T37), instead of black + a spinner while a film / episode starts: the title as a
 * glowing card whose edge fills with light ([TvFilmCard]), a staged status under it ("Asking addons… 3 of 5",
 * "1080p · Torrentio", torrent peers) and Choose source / Cancel, there from the first moment (2026-12-23, the owner: they
 * came after seconds, "so annoying"). When the stream is ready the card opens into the film.
 *
 * The player decides when it is up ([TvPlayerActivity.play]) and when it goes (its own stream READY, or an error); this
 * class only draws it. The same title's next cover (the next episode, another source) keeps its art.
 */
class TvLoadingCover(private val b: ActivityTvPlayerBinding) {
    private val root = b.loadingCover
    private val film = TvFilmCard(root.context)

    /** The title the art is for ("series:tt123"); null: a link / channel with no art. */
    var artKey: String? = null
        private set

    /** First good artwork wins (a later answer never swaps what is up). */
    var backdropUrl: String? = null
        private set
    var logoUrl: String? = null
        private set

    /** Up (false as soon as it starts to fade away). */
    var isUp = false
        private set

    /** How far the light is round the edge (0..1); only grows. */
    var filled = 0f
        private set

    val chooseButton: View get() = b.btnCoverSource
    val cancelButton: View get() = b.btnCoverCancel

    init {
        root.addView(film, 0, FrameLayout.LayoutParams(-1, -1))
        listOf(b.btnCoverSource, b.btnCoverCancel).forEach {
            it.typeface = TV_TITLE
            TvFocus.pill(it)
        }
    }

    /**
     * Up for a title. [key]: its art key (another key starts the art over; the same keeps it).
     * [title]: the film / show; [episode]: the episode line (null for a film). [chooser]: Choose
     * source and Cancel are offered (Stremio titles: their search can take a while). An IPTV film
     * starts at once and shows no pills, so a reflex OK never quits it (Back still leaves).
     */
    fun show(key: String?, title: String, episode: String?, chooser: Boolean) {
        film.rest()
        root.animate().cancel()
        root.alpha = 1f
        root.isVisible = true
        b.coverFoot.animate().cancel()
        b.coverFoot.alpha = 1f
        isUp = true
        if (key == null || key != artKey) {
            artKey = key
            backdropUrl = null
            logoUrl = null
            film.clear()
        } else film.picture(backdropUrl)
        film.words(title, episode)
        status(null)
        filled = 0f
        film.progress(0f, animate = false)
        film.waiting(true)
        b.coverButtons.isVisible = chooser
        focus()
    }

    /** The title's backdrop and logo for [key] (ignored when the cover has moved on to another title). */
    fun setArt(key: String?, backdrop: String?, logo: String?) {
        if (key != artKey) return
        if (backdropUrl == null && !backdrop.isNullOrBlank()) {
            backdropUrl = backdrop
            if (isUp) film.picture(backdrop)
        }
        if (logoUrl == null && !logo.isNullOrBlank()) {
            logoUrl = logo
            film.logo(logo)
        }
    }

    /** The status line under the card (empty: none). */
    fun status(text: CharSequence?) {
        b.coverStatus.text = text ?: ""
        b.coverStatus.visibility = if (text.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
    }

    /** The light runs on to [p] (0..1); never back (torrent and buffer numbers can step back). */
    fun progress(p: Float) {
        if (!isUp || p <= filled) return
        filled = p.coerceAtMost(1f)
        film.progress(filled)
    }

    /** The remote on its first pill (posted: never from inside a focus or layout callback). */
    fun focus() {
        root.post {
            if (!isUp || !b.coverButtons.isVisible) return@post
            if (!b.coverButtons.hasFocus()) b.btnCoverSource.requestFocus()
        }
    }

    /** What the Sources page shows at its top: this cover's art and words. */
    fun look(poster: String?): TvSources.Look = TvSources.Look(film.title, film.sub, backdropUrl, logoUrl, poster)

    /** Down: the card opens into the film once the stream is ready ([fade]), at once otherwise. */
    fun hide(fade: Boolean) {
        if (!isUp) return
        isUp = false
        root.animate().cancel()
        if (fade && root.isShown) {
            film.progress(1f)
            b.coverFoot.fadesWhole().animate().alpha(0f).setDuration(120).start()
            film.open { gone() }
        } else gone()
    }

    private fun gone() {
        // Up again meanwhile (the next episode right away).
        if (isUp) return
        root.isVisible = false
        film.rest()
        // The picture goes with it (a 1280x720 bitmap); the same title's next cover bakes it back.
        film.release()
    }
}
