package com.fahadali.lumora.ui.common

import android.content.Context
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.lumen.moments.MomentPolicy
import com.fahadali.lumora.ui.lumen.moments.Moments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Trailer moments on a long-pressed tile (docs/DESIGN_IDENTITY.md "As built" G.6): the menu opens as
 * it always did (the caller's), and when [MomentPolicy] allows it (Wi-Fi, no power saver, animations
 * on, the setting at "On Wi-Fi") the title's trailer plays alongside it: in a moment window that
 * grows out of a poster tile ([Moments.playWindow]), or in a wide card's own art box ([artBox],
 * [Moments.playInCard]).
 *
 * The trailer id comes from the title's saved meta (memory or disk); only when there is none, and
 * the policy allows a moment at all, one meta call (saved = true: shared with anyone else asking).
 * Nothing is fetched when the policy blocks. A Stremio film or series only (an episode plays its
 * show's trailer); anything else is just the menu. Shared by the poster grids, Search and Library.
 */
object TileMoments {

    /** A trailer id that takes longer than this to find is too late: the menu has moved on. */
    private const val FRESH_MS = 10_000L

    /**
     * [card] (showing [url] of [playlistId]) was long-pressed. [still]: whether the card still shows
     * that title once the id is found (a recycled tile shows another one).
     */
    fun onLongPress(card: View, playlistId: Long, url: String?, artBox: ViewGroup? = null, whole: Boolean = false, still: (() -> Boolean)? = null) {
        val u = url ?: return
        val ctx = card.context
        MomentPolicy.checkDevice(ctx)?.let { return no(u, "blocked $it") }
        val (type, id) = Stremio.parseKey(u) ?: return
        if (type != Stremio.TYPE_MOVIE && type != Stremio.TYPE_SERIES) return no(u, "is a $type")
        val app = ctx.applicationContext as? LumoraApp ?: return
        val owner = card.findViewTreeLifecycleOwner() ?: return no(u, "its page is gone")
        val showId = Stremio.showIdOf(id)
        val at = SystemClock.uptimeMillis()
        owner.lifecycleScope.launch {
            val yt = trailerOf(app, ctx, playlistId, type, showId) ?: return@launch no(u, "has none")
            if (SystemClock.uptimeMillis() - at > FRESH_MS) return@launch no(u, "came too late")
            if (!card.isAttachedToWindow || (still != null && !still())) return@launch no(u, "its menu is gone")
            if (artBox != null) Moments.playInCard(card, artBox, yt, whole = whole) else Moments.playWindow(card, yt)
        }
    }

    /** Why a long-press showed no trailer (debug log): said nowhere, it read as "only sometimes". */
    private fun no(url: String, why: String) = com.fahadali.lumora.data.PerfLog.log("moment $url none: $why")

    /** The title's first trailer: the saved meta's, else one meta call when a moment may play. */
    private suspend fun trailerOf(app: LumoraApp, ctx: Context, playlistId: Long, type: String, id: String): String? = try {
        val repo = app.stremioFor(playlistId)
        val saved = repo.savedMeta(type, id)
        // A copy saved without a trailer (an addon that had none that day) is asked again, not believed for good.
        val meta = saved?.takeIf { m -> m.trailers.any { it.isNotBlank() } }
            ?: if (MomentPolicy.checkDevice(ctx) == null) repo.meta(type, id) else saved
        // The first one that hasn't been refused here; when all were, the first (its still, and YouTube on a tap).
        val all = meta?.trailers.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        all.firstOrNull { !MomentPolicy.hasFailed(it) } ?: all.firstOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
